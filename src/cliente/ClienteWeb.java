package cliente;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/* Interface web do ThreadTalk (página em src/cliente/web/index.html).
 * O navegador não consegue abrir um socket TCP, então esta classe faz a ponte:
 * é um servidor HTTP local que abre um Socket com o Servidor para cada aba do navegador.
 *
 *   navegador  --HTTP-->  ClienteWeb  --Socket-->  Servidor
 */
public class ClienteWeb {

    // Uma sessão = uma aba do navegador
    private static class Sessao {
        final Socket socket;
        final DataInputStream in;
        final DataOutputStream out;
        final RecebedorImagem recebedor = new RecebedorImagem();

        Sessao(Socket socket, DataInputStream in, DataOutputStream out) {
            this.socket = socket;
            this.in = in;
            this.out = out;
        }
    }

    // Várias threads acessam ao mesmo tempo, por isso ConcurrentHashMap
    private static final ConcurrentHashMap<String, Sessao> sessoes = new ConcurrentHashMap<>();

    // Imagens que a página pode mostrar: id -> arquivo salvo.
    // O id é um UUID (nunca repete), senão o navegador mostra do cache uma imagem antiga com o mesmo id
    private static final ConcurrentHashMap<String, Path> imagens = new ConcurrentHashMap<>();

    public static void main(String[] args) throws IOException {
        int portaWeb = 8080;

        // Só aceita conexões da própria máquina
        HttpServer http = HttpServer.create(new InetSocketAddress("localhost", portaWeb), 0);

        // Cada requisição HTTP é atendida por uma Virtual Thread
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        http.createContext("/", ClienteWeb::pagina);
        http.createContext("/conectar", ClienteWeb::conectar);
        http.createContext("/eventos", ClienteWeb::eventos);
        http.createContext("/enviar", ClienteWeb::enviar);
        http.createContext("/imagem", ClienteWeb::enviarImagem);
        http.createContext("/enviarimg", ClienteWeb::enviarImagemDoDisco);
        http.createContext("/arquivo", ClienteWeb::arquivo);
        http.start();

        System.out.println("Interface web do ThreadTalk em: http://localhost:" + portaWeb);
    }

    // GET / -> envia a página index.html
    private static void pagina(HttpExchange ex) throws IOException {
        if (!ex.getRequestURI().getPath().equals("/")) {
            responder(ex, 404, "Não encontrado.");
            return;
        }
        byte[] html = lerPagina();
        if (html == null) {
            responder(ex, 500, "Página não encontrada (src/cliente/web/index.html).");
            return;
        }
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        ex.sendResponseHeaders(200, html.length);
        try (OutputStream corpo = ex.getResponseBody()) {
            corpo.write(html);
        }
    }

    // POST /conectar -> conecta no Servidor e responde o id da sessão (ou o erro)
    private static void conectar(HttpExchange ex) throws IOException {
        Map<String, String> dados = lerFormulario(lerCorpo(ex));
        String ip = dados.getOrDefault("ip", "").trim();
        String nick = dados.getOrDefault("nick", "").trim();

        int porta;
        try {
            porta = Integer.parseInt(dados.getOrDefault("porta", "").trim());
        } catch (NumberFormatException e) {
            responder(ex, 400, "Porta inválida.");
            return;
        }
        if (ip.isEmpty() || nick.isEmpty()) {
            responder(ex, 400, "Preencha todos os campos.");
            return;
        }

        Socket socket = null;
        try {
            socket = new Socket(ip, porta);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());

            // Mesmo handshake da TelaInicial
            String promptServidor = in.readUTF();
            if (promptServidor.startsWith("NICK_REQ")) {
                out.writeUTF(nick);
                out.flush();
            }

            String resposta = in.readUTF();
            if (resposta.contains("Bem-vindo")) {
                String id = UUID.randomUUID().toString();
                sessoes.put(id, new Sessao(socket, in, out));
                System.out.println("[web] @" + nick + " conectado");
                responder(ex, 200, id + "\n" + resposta);
            } else {
                // Nickname em uso ou inválido
                socket.close();
                responder(ex, 409, resposta.replace("[Servidor] ", ""));
            }
        } catch (IOException e) {
            if (socket != null) socket.close();
            responder(ex, 502, "Falha ao conectar em " + ip + ":" + porta);
        }
    }

    // GET /eventos -> a resposta fica aberta e repassa ao navegador cada mensagem do Servidor (igual ao ServerListener)
    private static void eventos(HttpExchange ex) throws IOException {
        String id = lerParametro(ex, "id");
        Sessao s = sessoes.get(id);
        if (s == null) {
            responder(ex, 404, "Sessão não encontrada.");
            return;
        }

        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, 0); // 0 = a resposta fica aberta

        try (OutputStream corpo = ex.getResponseBody()) {
            while (true) {
                String msg = s.in.readUTF();

                // Partes de imagem não vão para o navegador: quando a imagem fica pronta, manda só o aviso
                // [IMAGEM] <conversa> <remetente> <id>
                if (RecebedorImagem.ehImagem(msg)) {
                    RecebedorImagem.Imagem imagem = s.recebedor.receber(msg);
                    if (imagem == null) continue;
                    String idImagem = UUID.randomUUID().toString();
                    imagens.put(idImagem, imagem.arquivo());
                    msg = "[IMAGEM] " + imagem.conversa() + " " + imagem.remetente() + " " + idImagem;
                }

                // Formato do navegador: cada linha começa com "data: " e termina com uma linha em branco
                StringBuilder evento = new StringBuilder();
                for (String linha : msg.split("\n", -1)) {
                    evento.append("data: ").append(linha).append("\n");
                }
                evento.append("\n");

                corpo.write(evento.toString().getBytes(StandardCharsets.UTF_8));
                corpo.flush();
            }
        } catch (IOException e) {
            // Conexão encerrada
        } finally {
            sessoes.remove(id);
            s.recebedor.fechar();
            s.socket.close();
        }
    }

    // POST /enviar -> manda o texto para o Servidor
    private static void enviar(HttpExchange ex) throws IOException {
        Sessao s = sessoes.get(lerParametro(ex, "id"));
        if (s == null) {
            responder(ex, 404, "Sessão não encontrada.");
            return;
        }

        String texto = lerCorpo(ex);
        if (texto.isBlank()) {
            responder(ex, 400, "Mensagem vazia.");
            return;
        }

        try {
            // Duas requisições podem chegar ao mesmo tempo, então sincronizamos a escrita
            synchronized (s.out) {
                s.out.writeUTF(texto);
                s.out.flush();
            }
            responder(ex, 204, null);
        } catch (IOException e) {
            responder(ex, 502, "Conexão com o servidor perdida.");
        }
    }

    // POST /imagem?destino=... -> envia a imagem (corpo = bytes do arquivo) em segundo plano
    private static void enviarImagem(HttpExchange ex) throws IOException {
        Sessao s = sessoes.get(lerParametro(ex, "id"));
        if (s == null) {
            responder(ex, 404, "Sessão não encontrada.");
            return;
        }

        byte[] dados;
        try (InputStream corpo = ex.getRequestBody()) {
            dados = corpo.readNBytes(EnviadorImagem.TAMANHO_MAXIMO + 1); // lê no máximo 1 byte além do limite
        }
        String destino = lerParametro(ex, "destino");
        String erro = EnviadorImagem.validar(destino, dados);
        if (erro != null) {
            responder(ex, 400, erro);
            return;
        }
        EnviadorImagem.enviarEmSegundoPlano(s.out, destino, lerParametro(ex, "nome"), dados);
        responder(ex, 204, null);
    }

    // POST /enviarimg?destino=... (corpo = caminho do arquivo nesta máquina) -> lê o arquivo e envia, igual ao terminal.
    // Responde o id da imagem, para a página mostrar a miniatura.
    private static void enviarImagemDoDisco(HttpExchange ex) throws IOException {
        Sessao s = sessoes.get(lerParametro(ex, "id"));
        if (s == null) {
            responder(ex, 404, "Sessão não encontrada.");
            return;
        }
        Path arquivo;
        try {
            arquivo = Path.of(lerCorpo(ex).trim()).toAbsolutePath();
        } catch (InvalidPathException e) {
            responder(ex, 400, "Caminho inválido.");
            return;
        }
        if (!Files.isRegularFile(arquivo)) {
            responder(ex, 400, "Arquivo não encontrado: " + arquivo);
            return;
        }
        if (Files.size(arquivo) > EnviadorImagem.TAMANHO_MAXIMO) {
            responder(ex, 400, "Imagem muito grande (máximo 10 MB).");
            return;
        }
        byte[] dados = Files.readAllBytes(arquivo);
        String destino = lerParametro(ex, "destino");
        String erro = EnviadorImagem.validar(destino, dados);
        if (erro != null) {
            responder(ex, 400, erro);
            return;
        }
        EnviadorImagem.enviarEmSegundoPlano(s.out, destino, arquivo.getFileName().toString(), dados);
        String idImagem = UUID.randomUUID().toString();
        imagens.put(idImagem, arquivo);
        responder(ex, 200, idImagem);
    }

    // GET /arquivo?n=... -> devolve uma imagem recebida
    private static void arquivo(HttpExchange ex) throws IOException {
        Path arquivo = imagens.get(lerParametro(ex, "n"));
        if (arquivo == null || !Files.exists(arquivo)) {
            responder(ex, 404, "Imagem não encontrada.");
            return;
        }
        byte[] dados = Files.readAllBytes(arquivo);
        String nome = arquivo.toString().toLowerCase();
        String tipo = nome.endsWith(".png") ? "image/png" : nome.endsWith(".webp") ? "image/webp" : "image/jpeg";
        ex.getResponseHeaders().set("Content-Type", tipo);
        ex.getResponseHeaders().set("Cache-Control", "max-age=3600");
        ex.sendResponseHeaders(200, dados.length);
        try (OutputStream corpo = ex.getResponseBody()) {
            corpo.write(dados);
        }
    }

    // ---------- Auxiliares ----------

    // Lê a página de src/ (rodando da pasta do projeto ou da pasta de cima) e, se não achar, da pasta das classes compiladas
    private static byte[] lerPagina() throws IOException {
        for (Path arquivo : new Path[]{Path.of("src/cliente/web/index.html"), Path.of("ThreadTalk/src/cliente/web/index.html")}) {
            if (Files.exists(arquivo)) return Files.readAllBytes(arquivo);
        }

        try (InputStream recurso = ClienteWeb.class.getResourceAsStream("web/index.html")) {
            return recurso != null ? recurso.readAllBytes() : null;
        }
    }

    private static void responder(HttpExchange ex, int status, String texto) throws IOException {
        if (texto == null) {
            ex.sendResponseHeaders(status, -1); // sem corpo
            ex.close();
            return;
        }
        byte[] bytes = texto.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream corpo = ex.getResponseBody()) {
            corpo.write(bytes);
        }
    }

    private static String lerCorpo(HttpExchange ex) throws IOException {
        try (InputStream corpo = ex.getRequestBody()) {
            return new String(corpo.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    // Converte "ip=localhost&porta=4444&nick=ana" em um Map
    private static Map<String, String> lerFormulario(String texto) {
        Map<String, String> dados = new HashMap<>();
        for (String par : texto.split("&")) {
            String[] chaveValor = par.split("=", 2);
            if (chaveValor.length == 2) {
                dados.put(URLDecoder.decode(chaveValor[0], StandardCharsets.UTF_8),
                        URLDecoder.decode(chaveValor[1], StandardCharsets.UTF_8));
            }
        }
        return dados;
    }

    private static String lerParametro(HttpExchange ex, String nome) {
        String query = ex.getRequestURI().getRawQuery();
        if (query == null) return "";
        return lerFormulario(query).getOrDefault(nome, "");
    }
}
