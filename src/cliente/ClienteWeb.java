package cliente;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/* Interface web do ThreadTalk (página em src/cliente/web/index.html).
 *
 * O navegador não consegue abrir um socket TCP direto com o nosso Servidor, então esta classe faz a ponte:
 * ela é um pequeno servidor HTTP local e, para cada aba do navegador, abre um Socket com o Servidor do chat
 * (do mesmo jeito que a TelaInicial/ProtocolClient fazem).
 *
 *   navegador  --HTTP-->  ClienteWeb  --Socket TCP (writeUTF/readUTF)-->  Servidor
 *
 * Rotas:
 *   GET  /                  -> devolve a página
 *   POST /conectar          -> abre o Socket e faz o handshake do nickname
 *   GET  /eventos?id=...    -> fica aberta e repassa ao navegador cada mensagem que chega do Servidor
 *   POST /enviar?id=...     -> envia ao Servidor o texto digitado
 */
public class ClienteWeb {

    // Uma sessão = uma aba do navegador conectada ao chat
    private static class Sessao {
        final Socket socket;
        final DataInputStream in;
        final DataOutputStream out;

        Sessao(Socket socket, DataInputStream in, DataOutputStream out) {
            this.socket = socket;
            this.in = in;
            this.out = out;
        }
    }

    // Acessado por várias threads ao mesmo tempo (uma por requisição), por isso ConcurrentHashMap
    private static final ConcurrentHashMap<String, Sessao> sessoes = new ConcurrentHashMap<>();

    public static void main(String[] args) throws IOException {
        int portaWeb = 8080;

        // Só aceita conexões da própria máquina: cada usuário roda o seu ClienteWeb
        HttpServer http = HttpServer.create(new InetSocketAddress("localhost", portaWeb), 0);

        // Cada requisição HTTP é atendida por uma Virtual Thread
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        http.createContext("/", ClienteWeb::pagina);
        http.createContext("/conectar", ClienteWeb::conectar);
        http.createContext("/eventos", ClienteWeb::eventos);
        http.createContext("/enviar", ClienteWeb::enviar);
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

    // POST /conectar (ip, porta, nick) -> responde "id\nmensagem de boas-vindas" ou o erro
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

            // Mesmo handshake da TelaInicial: lê o pedido de nickname e envia o nome escolhido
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

    // GET /eventos?id=... -> a resposta fica aberta (Server-Sent Events): cada readUTF vira um evento para o navegador.
    // Faz o mesmo papel do ServerListener do cliente de terminal.
    private static void eventos(HttpExchange ex) throws IOException {
        String id = lerParametro(ex, "id");
        Sessao s = sessoes.get(id);
        if (s == null) {
            responder(ex, 404, "Sessão não encontrada.");
            return;
        }

        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, 0); // 0 = tamanho desconhecido: a resposta continua aberta

        try (OutputStream corpo = ex.getResponseBody()) {
            while (true) {
                String msg = s.in.readUTF(); // bloqueia até o Servidor mandar algo

                // Formato SSE: cada linha começa com "data: " e uma linha em branco fecha o evento
                StringBuilder evento = new StringBuilder();
                for (String linha : msg.split("\n", -1)) {
                    evento.append("data: ").append(linha).append("\n");
                }
                evento.append("\n");

                corpo.write(evento.toString().getBytes(StandardCharsets.UTF_8));
                corpo.flush();
            }
        } catch (IOException e) {
            // O Servidor encerrou a conexão (/q ou queda) ou a aba foi fechada
        } finally {
            sessoes.remove(id);
            s.socket.close();
        }
    }

    // POST /enviar?id=... (corpo = texto) -> repassa ao Servidor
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
            // A página pode mandar duas requisições ao mesmo tempo (ex: atualização da lista + mensagem digitada),
            // atendidas por threads diferentes: o synchronized evita que as duas escritas se misturem no socket
            synchronized (s.out) {
                s.out.writeUTF(texto);
                s.out.flush();
            }
            responder(ex, 204, null);
        } catch (IOException e) {
            responder(ex, 502, "Conexão com o servidor perdida.");
        }
    }

    // ---------- Auxiliares ----------

    // Lê a página direto de src/ (rodando a partir da pasta do projeto): assim qualquer mudança no HTML aparece ao recarregar.
    // Se não achar, usa a cópia que a IDE coloca junto das classes compiladas (pode estar desatualizada).
    private static byte[] lerPagina() throws IOException {
        Path arquivo = Path.of("src", "cliente", "web", "index.html");
        if (Files.exists(arquivo)) return Files.readAllBytes(arquivo);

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
