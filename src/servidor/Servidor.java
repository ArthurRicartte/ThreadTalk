package servidor;

import java.net.*;
import java.io.*;

/*O nosso server ele se conecta com o cliente e realiza as operacoes de enviar/receber mensagens
 * dentro de uma thread chamada ClientHandler*/

public class Servidor {
    //Exibe as infos de ip + porta do servidor:
    public static void printServerSocket(ServerSocket s) {
        System.out.println("" + s.getInetAddress().getHostAddress() + ":" + s.getLocalPort());
    }

    //Exibe o par de endpoints cliente servidor:
    public static void printSocket(Socket s) {
        System.out.println("Servidor (endPoint): " + s.getLocalAddress().getHostAddress() + ":" + s.getLocalPort() + " -> " +
                s.getInetAddress().getHostAddress() + ":" + s.getPort());
    }

    //Rodando servidor de forma concorrente com Virtual Threads
    public static void main(String[] args) throws IOException {
        int porta = 4444;

        // Tamanho da fila de conexões que chegaram e ainda não passaram pelo accept(). O padrão do Java é 50:
        // no TesteCarga, com 200+ clientes conectando ao mesmo tempo, a fila enchia e alguns ficavam esperando para sempre
        int backlog = 1024;

        //Criando um socket de conexao
        try (ServerSocket serverSocket = new ServerSocket(porta, backlog)) {
            printServerSocket(serverSocket);

            /*Loop para:
             * Se conectar com o cliente e "conversar com ele via thread virtual"
             */
            while (true) {
                Socket clientSocket = serverSocket.accept();
                printSocket(clientSocket);

                Thread clientThread = Thread.ofVirtual().unstarted(new ClientHandler(clientSocket));
                clientThread.start();
            }
        } catch (IOException e) {
            System.err.println("ERRO NO SERVIDOR: " + e.getMessage());
            System.exit(0);
        }
    }
}
