package cliente;

import java.net.*;
import java.io.*;
import java.util.*;
import javax.swing.SwingUtilities;

/* Cliente com tratamento de erros de conexão, quedas de rede e encerramento limpo */
public class ProtocolClient {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new TelaInicial().setVisible(true));
    }

    //Quando a interface perceber que a conexão com o servidor deu certo, ela chama essa função e direciona o programa para o terminal
    public static void iniciarSessaoCLI(Socket socket, DataInputStream in, DataOutputStream out, String nickname, String boasVindas) {

        //Thread cliente apenas envia respostas, permitindo concorrência:
        Thread cliThread = new Thread(() -> {
            try (socket; in; out; Scanner stdIn = new Scanner(System.in)) {
                System.out.println("Conectado como @" + nickname + " -> " +
                        socket.getInetAddress().getHostAddress() + ":" + socket.getPort());
                System.out.println(boasVindas);

                Thread listenerThread = Thread.startVirtualThread(new ServerListener(in));

                while (true) {
                    System.out.print("> ");
                    if (!stdIn.hasNextLine()) break;
                    String fromUser = stdIn.nextLine();

                    out.writeUTF(fromUser);
                    out.flush();

                    //Condição de finalização da conexão com o servidor
                    if (fromUser.equalsIgnoreCase("/q")) {
                        listenerThread.interrupt();
                        break;
                    }
                }

              //Exibindo mensagens de erro:
            } catch (IOException e) {
                System.err.println("[Erro] Falha de I/O na comunicação: " + e.getMessage());
            } finally {
                System.out.println("Sessão encerrada.");
                System.exit(0);
            }
        });
        cliThread.start();
    }
}