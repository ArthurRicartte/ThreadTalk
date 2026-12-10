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
        final RecebedorArquivo recebedor = new RecebedorArquivo();

        Sessao(Socket socket, DataInputStream in, DataOutputStream out) {
            this.socket = socket;
            this.in = in;
            this.out = out;
        }
    }

    // Várias threads acessam ao mesmo tempo, por isso ConcurrentHashMap
    private static final ConcurrentHashMap<String, Sessao> sessoes = new ConcurrentHashMap<>();

    // Arquivos (imagem, áudio, vídeo) que a página pode mostrar: id -> arquivo salvo.
    // O id é um UUID (nunca repete), senão o navegador mostra do cache um arquivo antigo com o mesmo id
    private static final ConcurrentHashMap<String, Path> arquivos = new ConcurrentHashMap<>();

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
        http.createContext("/anexar", ClienteWeb::anexar);
        http.createContext("/enviararq", ClienteWeb::enviarArquivoDoDisco);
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

                // Partes de arquivo não vão para o navegador: quando o arquivo fica pronto, manda só o aviso
                // [ARQUIVO] <conversa> <remetente> <tipo> <id> <nome>
                if (RecebedorArquivo.ehArquivo(msg)) {
                    RecebedorArquivo.Arquivo arquivo = s.recebedor.receber(msg);
                    if (arquivo == null) continue;
                    String idArquivo = UUID.randomUUID().toString();
                    arquivos.put(idArquivo, arquivo.caminho());
                    msg = "[ARQUIVO] " + arquivo.conversa() + " " + arquivo.remetente() + " " + arquivo.tipo()
                            + " " + idArquivo + " " + arquivo.caminho().getFileName();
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

    // POST /anexar?destino=... -> envia o arquivo escolhido no navegador (corpo = bytes do arquivo) em segundo plano.
    // Responde o tipo (imagem, audio ou video), para a página mostrar na hora.
    private static void anexar(HttpExchange ex) throws IOException {
        Sessao s = sessoes.get(lerParametro(ex, "id"));
        if (s == null) {
            responder(ex, 404, "Sessão não encontrada.");
            return;
        }

        byte[] dados;
        try (InputStream corpo = ex.getRequestBody()) {
            dados = corpo.readNBytes(EnviadorArquivo.TAMANHO_MAXIMO + 1); // lê no máximo 1 byte além do limite
        }
        String destino = lerParametro(ex, "destino");
        String erro = EnviadorArquivo.validar(destino, dados);
        if (erro != null) {
            responder(ex, 400, erro);
            return;
        }
        EnviadorArquivo.enviarEmSegundoPlano(s.out, destino, lerParametro(ex, "nome"), dados);
        responder(ex, 200, EnviadorArquivo.tipo(EnviadorArquivo.extensao(dados)));
    }

    // POST /enviararq?destino=... (corpo = caminho do arquivo nesta máquina) -> lê o arquivo e envia, igual ao terminal.
    // Responde "<tipo> <id>", para a página mostrar o arquivo na conversa.
    private static void enviarArquivoDoDisco(HttpExchange ex) throws IOException {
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
        if (Files.size(arquivo) > EnviadorArquivo.TAMANHO_MAXIMO) {
            responder(ex, 400, "Arquivo muito grande (máximo 50 MB).");
            return;
        }
        byte[] dados = Files.readAllBytes(arquivo);
        String destino = lerParametro(ex, "destino");
        String erro = EnviadorArquivo.validar(destino, dados);
        if (erro != null) {
            responder(ex, 400, erro);
            return;
        }
        EnviadorArquivo.enviarEmSegundoPlano(s.out, destino, arquivo.getFileName().toString(), dados);
        String idArquivo = UUID.randomUUID().toString();
        arquivos.put(idArquivo, arquivo);
        responder(ex, 200, EnviadorArquivo.tipo(EnviadorArquivo.extensao(dados)) + " " + idArquivo);
    }

    // GET /arquivo?n=... -> devolve um arquivo recebido ou enviado.
    // O player de áudio/vídeo pode pedir só um pedaço (cabeçalho Range), por exemplo ao pular para o meio da música.
    private static void arquivo(HttpExchange ex) throws IOException {
        Path arquivo = arquivos.get(lerParametro(ex, "n"));
        if (arquivo == null || !Files.exists(arquivo)) {
            responder(ex, 404, "Arquivo não encontrado.");
            return;
        }
        long tamanho = Files.size(arquivo);
        long inicio = 0, fim = tamanho - 1;
        int status = 200;

        // Range: "bytes=inicio-" ou "bytes=inicio-fim"
        String range = ex.getRequestHeaders().getFirst("Range");
        if (range != null && range.matches("bytes=\\d+-\\d*")) {
            String[] partes = range.substring(6).split("-", -1);
            inicio = Long.parseLong(partes[0]);
            if (!partes[1].isEmpty()) fim = Math.min(Long.parseLong(partes[1]), tamanho - 1);
            if (inicio > fim) {
                ex.getResponseHeaders().set("Content-Range", "bytes */" + tamanho);
                responder(ex, 416, null);
                return;
            }
            status = 206;
            ex.getResponseHeaders().set("Content-Range", "bytes " + inicio + "-" + fim + "/" + tamanho);
        }

        ex.getResponseHeaders().set("Content-Type", tipoConteudo(arquivo));
        ex.getResponseHeaders().set("Accept-Ranges", "bytes");
        ex.getResponseHeaders().set("Cache-Control", "max-age=3600");
        ex.sendResponseHeaders(status, fim - inicio + 1);
        try (InputStream in = Files.newInputStream(arquivo); OutputStream corpo = ex.getResponseBody()) {
            in.skipNBytes(inicio);
            byte[] buffer = new byte[64 * 1024];
            long faltam = fim - inicio + 1;
            while (faltam > 0) {
                int lidos = in.read(buffer, 0, (int) Math.min(buffer.length, faltam));
                if (lidos < 0) break;
                corpo.write(buffer, 0, lidos);
                faltam -= lidos;
            }
        } catch (IOException e) {
            // O navegador cancelou (ex.: o player pulou para outro ponto)
        }
    }

    // Content-Type pelo formato real (primeiros bytes), não pelo nome
    private static String tipoConteudo(Path arquivo) throws IOException {
        String extensao;
        try (InputStream in = Files.newInputStream(arquivo)) {
            extensao = EnviadorArquivo.extensao(in.readNBytes(12));
        }
        if (extensao == null) return "application/octet-stream";
        return switch (extensao) {
            case ".png" -> "image/png";
            case ".jpg" -> "image/jpeg";
            case ".webp" -> "image/webp";
            case ".mp3" -> "audio/mpeg";
            case ".wav" -> "audio/wav";
            default -> "video/mp4";
        };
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
