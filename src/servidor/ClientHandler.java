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
                if (tentativaNick.isEmpty() || tentativaNick.contains(" ") || tentativaNick.startsWith("@") || tentativaNick.equalsIgnoreCase("/list")) {
                    out.writeUTF("[Servidor] Nickname inválido (sem espaços, '@' e não pode ser /list). Tente novamente.");
                    out.flush();
                    continue;
                }

                // putIfAbsent garante atomicidade caso dois clientes tentem o mesmo nick ao mesmo tempo (insere e verifica se deu certo)
                if (clientesOnline.putIfAbsent(tentativaNick, out) == null) {
                    this.nickname = tentativaNick;
                    out.writeUTF("[Servidor] Bem-vindo, " + nickname + "! Use '/help' para ver todos os comandos possiveis.");
                    out.flush();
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
                    out.writeUTF("[Servidor] Desconectado.");
                    out.flush();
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

                    out.writeUTF(lista.toString());
                    out.flush();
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

                    out.writeUTF(ajuda);
                    out.flush();
                    continue;
                }

                // Grupos: comandos (/criar, /entrar...) e mensagens (#grupo texto)
                if (ComandosGrupo.tratar(fromClient, nickname, out)) continue;
                // Formato de mensagem privada: @usuario texto da mensagem
                if (fromClient.startsWith("@")) {
                    int espacoIndex = fromClient.indexOf(' ');

                    //Verificando se o cliente digitiou uma mensagem vazia: @ ou "@ "
                    if (espacoIndex == -1 || espacoIndex == 1) {
                        out.writeUTF("[Servidor] Formato inválido. Use: @usuario sua mensagem");
                        out.flush();
                        continue;
                    }

                    //Caso escreva uma mensagem corretamente: @NICK_DESTINATÁRIO MENSAGEM, armazena o destinarário e a mensagem
                    String destinatario = fromClient.substring(1, espacoIndex);
                    String conteudo = fromClient.substring(espacoIndex + 1);

                    //Enviando mensagem:
                    enviarMensagemPrivada(destinatario, conteudo, out);
                } else {
                    out.writeUTF("[Servidor] Na Fase 1, envie mensagens diretas usando: @usuario mensagem");
                    out.flush();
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

    private void enviarMensagemPrivada(String destinatario, String conteudo, DataOutputStream remetenteOut) throws IOException {
        DataOutputStream destinoOut = clientesOnline.get(destinatario);

        if (destinoOut == null) {
            remetenteOut.writeUTF("[Servidor] Usuário '@" + destinatario + "' não encontrado ou offline.");
            remetenteOut.flush();
            return;
        }

        // Sincroniza apenas na escrita do stream do destinatário para evitar mistura de bytes

        //Caso receba mensagem
        synchronized (destinoOut) {
            destinoOut.writeUTF("[DM de @" + this.nickname + "]: " + conteudo);
            destinoOut.flush();
        }

        //Caso envie mensagem
        remetenteOut.writeUTF("[Para @" + destinatario + "]: " + conteudo);
        remetenteOut.flush();
    }
}