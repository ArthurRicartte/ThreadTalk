package cliente;

import java.net.*;
import java.io.*;
import java.nio.file.*;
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

                    // Envio de arquivo (imagem, áudio ou vídeo): /enviararq <#grupo|@usuario> <caminho do arquivo>
                    // (o nome antigo /enviarimg também funciona)
                    if (fromUser.startsWith("/enviararq") || fromUser.startsWith("/enviarimg")) {
                        enviarArquivo(out, fromUser);
                        continue;
                    }

                    // synchronized: o envio de arquivo também escreve neste out, em outra thread
                    synchronized (out) {
                        out.writeUTF(fromUser);
                        out.flush();
                    }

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

    private static void enviarArquivo(DataOutputStream out, String comando) {
        String[] partes = comando.split(" ", 3);
        if (partes.length < 3) {
            System.out.println("Use: /enviararq <#grupo|@usuario> <caminho do arquivo>");
            return;
        }
        String destino = partes[1];
        Path arquivo = Path.of(partes[2].trim());
        try {
            if (Files.size(arquivo) > EnviadorArquivo.TAMANHO_MAXIMO) {
                System.out.println("Arquivo muito grande (máximo 50 MB).");
                return;
            }
            byte[] dados = Files.readAllBytes(arquivo);
            String erro = EnviadorArquivo.validar(destino, dados);
            if (erro != null) {
                System.out.println(erro);
                return;
            }
            EnviadorArquivo.enviarEmSegundoPlano(out, destino, arquivo.getFileName().toString(), dados);
            System.out.println("Enviando " + arquivo.getFileName() + " para " + destino + "...");
        } catch (IOException e) {
            System.out.println("Não foi possível ler o arquivo: " + arquivo);
        }
    }
}