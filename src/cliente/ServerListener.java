package cliente;

import java.io.*;
import java.net.*;

/*ServerListener atua em conjunto com ProtocolClient:
 *ServerListener = Pega toda mensagem que receber
 * ProtocolClient = Envia tudo que escrever
*/
public class ServerListener implements Runnable {
    //Armazenando o pacote de input que o cliente possui
    private final DataInputStream in;

    public ServerListener(DataInputStream in) {
        this.in = in;
    }

    //Função run que vai sempre receber os inputs provenientes do server
    @Override
    public void run() {
        RecebedorArquivo recebedor = new RecebedorArquivo();
        try {
            while (!Thread.currentThread().isInterrupted()) {
                String mensagemServidor = in.readUTF();

                // Partes de arquivo não aparecem na tela: só o aviso quando o arquivo termina de chegar
                if (RecebedorArquivo.ehArquivo(mensagemServidor)) {
                    RecebedorArquivo.Arquivo arquivo = recebedor.receber(mensagemServidor);
                    if (arquivo == null) continue;
                    String oque = switch (arquivo.tipo()) {
                        case "audio" -> "um áudio";
                        case "video" -> "um vídeo";
                        default -> "uma imagem";
                    };
                    mensagemServidor = "[" + arquivo.conversa() + "] @" + arquivo.remetente()
                            + " enviou " + oque + ": " + arquivo.caminho();
                }

                System.out.println("\n" + mensagemServidor);
                System.out.print("> "); // Mantém o prompt visual limpo
            }
        } catch (EOFException | SocketException e) {
            System.out.println("\n[!] Conexão com o servidor foi encerrada.");
        } catch (IOException e) {
            System.err.println("\n[Erro] Falha ao ler dados do servidor: " + e.getMessage());
        } finally {
            recebedor.fechar();
        }
    }
}