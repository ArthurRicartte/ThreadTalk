package servidor;

import java.io.*;
import java.net.*;
import java.util.concurrent.ConcurrentHashMap;

//ClienteHandler: responsável por intermediar os clientes: é ativado após o socket de conexão "achar um cliente"
public class ClientHandler implements Runnable {
    // Mapa thread-safe compartilhado entre todas as Virtual Threads: Nickname -> Fluxo de saída
    private static final ConcurrentHashMap<String, DataOutputStream> clientesOnline = new ConcurrentHashMap<>();

    //Nick do usuário + seu pacote out (utilizado para enviar mensagens)
    private final Socket socket;
    private String nickname;

    //Construtor da classe:
    public ClientHandler(Socket socket) {
        this.socket = socket;
    }

    @Override
    public void run() {
        //Exibindo as infos do cliente no servidor
        String clientAddress = socket.getInetAddress().getHostAddress() + ":" + socket.getPort();
        System.out.println("[+] Cliente conectado: " + clientAddress);

        //Criando os pacotes de entrada e saída para o servidor:
        try (
                DataInputStream in = new DataInputStream(socket.getInputStream());
                DataOutputStream out = new DataOutputStream(socket.getOutputStream())
        ) {
            // Handshake de identificação (registro único do nickname)
            while (true) {
                out.writeUTF("NICK_REQ: Digite seu nickname:");
                out.flush();

                //Verifica se o nick do cliente é valido:
                String tentativaNick = in.readUTF().trim();
                if (tentativaNick.isEmpty() || tentativaNick.contains(" ") || tentativaNick.startsWith("@")
                        || tentativaNick.startsWith("#") || tentativaNick.startsWith("/")) {
                    out.writeUTF("[Servidor] Nickname inválido (sem espaços e sem começar com '@', '#' ou '/'). Tente novamente.");
                    out.flush();
                    continue;
                }

                // putIfAbsent garante atomicidade caso dois clientes tentem o mesmo nick ao mesmo tempo (insere e verifica se deu certo)
                if (clientesOnline.putIfAbsent(tentativaNick, out) == null) {
                    this.nickname = tentativaNick;
                    // A partir do putIfAbsent outras threads já podem escrever neste 'out', então usamos o envio sincronizado
                    GerenciadorGrupos.enviar(out, "[Servidor] Bem-vindo, " + nickname + "! Use '/help' para ver todos os comandos possiveis.");
                    System.out.println("[*] " + clientAddress + " registrado como @" + nickname);
                    break;
                } else {
                    out.writeUTF("[Servidor] O nickname '" + tentativaNick + "' já está em uso. Escolha outro.");
                    out.flush();
                }
            }

            // Loop principal de troca de mensagens
            while (true) {
                String fromClient = in.readUTF();

                //Caso o cliente queira sair:
                if (fromClient.equalsIgnoreCase("/q")) {
                    GerenciadorGrupos.enviar(out, "[Servidor] Desconectado.");
                    break;
                }

                //Lista todos os clientes conectados
                if (fromClient.equalsIgnoreCase("/list")) {
                    StringBuilder lista = new StringBuilder("[Online] Usuários conectados (" + clientesOnline.size() + "):");

                    for (String nick : clientesOnline.keySet()) {
                        if (nick.equals(this.nickname)) {
                            lista.append("\n  - @").append(nick).append(" (você)");
                        } else {
                            lista.append("\n  - @").append(nick);
                        }
                    }

                    GerenciadorGrupos.enviar(out, lista.toString());
                    continue;
                }

                //Mostra todos os comandos disponíveis
                if (fromClient.equalsIgnoreCase("/help")) {
                    String ajuda = "[Ajuda] Comandos disponíveis:"
                            + "\n  /help                 - mostra esta lista"
                            + "\n  /list                 - lista os usuários online"
                            + "\n  @usuario <mensagem>     - envia mensagem privada (DM)"
                            + "\n  #grupo <mensagem>       - envia mensagem para um grupo"
                            + "\n  /criar <nome>           - cria um grupo e entra nele"
                            + "\n  /entrar <nome>          - entra em um grupo existente"
                            + "\n  /sairgrupo <nome>       - sai de um grupo"
                            + "\n  /membros <nome>         - lista os membros de um grupo"
                            + "\n  /grupos               - lista os grupos existentes"
                            + "\n  /q                    - sai do chat";

                    GerenciadorGrupos.enviar(out, ajuda);
                    continue;
                }

                // Grupos: comandos (/criar, /entrar...) e mensagens (#grupo texto)
                if (ComandosGrupo.tratar(fromClient, nickname, out)) continue;
                // Formato de mensagem privada: @usuario texto da mensagem
                if (fromClient.startsWith("@")) {
                    int espacoIndex = fromClient.indexOf(' ');

                    //Verificando se o cliente digitiou uma mensagem vazia: @ ou "@ "
                    if (espacoIndex == -1 || espacoIndex == 1) {
                        GerenciadorGrupos.enviar(out, "[Servidor] Formato inválido. Use: @usuario sua mensagem");
                        continue;
                    }

                    //Caso escreva uma mensagem corretamente: @NICK_DESTINATÁRIO MENSAGEM, armazena o destinarário e a mensagem
                    String destinatario = fromClient.substring(1, espacoIndex);
                    String conteudo = fromClient.substring(espacoIndex + 1);

                    //Enviando mensagem:
                    enviarMensagemPrivada(destinatario, conteudo, out);
                } else {
                    GerenciadorGrupos.enviar(out, "[Servidor] Comando desconhecido. Use /help para ver os comandos.");
                }
            }

          //Bateria de verificações de erros
        } catch (EOFException | SocketException e) {
            System.out.println("[!] Conexão encerrada abruptamente por: " + (nickname != null ? "@" + nickname : clientAddress));
        } catch (IOException e) {
            System.err.println("[Erro] Falha na comunicação: " + e.getMessage());
        } finally {
            // Remove o usuário do mapa ao sair para liberar o nickname
            if (nickname != null) {
                GerenciadorGrupos.removerUsuario(nickname);   // <- antes da linha abaixo
                clientesOnline.remove(nickname);
                System.out.println("[-] @" + nickname + " saiu.");
            }
            try {
                socket.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    // Toda escrita em um 'out' passa por GerenciadorGrupos.enviar, que faz synchronized(out):
    // como a thread dona e as threads de outros usuários usam o MESMO lock, as mensagens não se misturam.
    private void enviarMensagemPrivada(String destinatario, String conteudo, DataOutputStream remetenteOut) {
        DataOutputStream destinoOut = clientesOnline.get(destinatario);

        if (destinoOut == null) {
            GerenciadorGrupos.enviar(remetenteOut, "[Servidor] Usuário '@" + destinatario + "' não encontrado ou offline.");
            return;
        }

        //Caso receba mensagem (se o destinatário caiu, o envio falha mas o remetente continua conectado)
        if (!GerenciadorGrupos.enviar(destinoOut, "[DM de @" + this.nickname + "]: " + conteudo)) {
            GerenciadorGrupos.enviar(remetenteOut, "[Servidor] Não foi possível entregar a mensagem para '@" + destinatario + "'.");
            return;
        }

        //Caso envie mensagem
        GerenciadorGrupos.enviar(remetenteOut, "[Para @" + destinatario + "]: " + conteudo);
    }
}