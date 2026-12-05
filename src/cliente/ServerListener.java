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
        RecebedorImagem recebedor = new RecebedorImagem();
        try {
            while (!Thread.currentThread().isInterrupted()) {
                String mensagemServidor = in.readUTF();

                // Partes de imagem não aparecem na tela: só o aviso quando a imagem termina de chegar
                if (RecebedorImagem.ehImagem(mensagemServidor)) {
                    RecebedorImagem.Imagem imagem = recebedor.receber(mensagemServidor);
                    if (imagem == null) continue;
                    mensagemServidor = "[" + imagem.conversa() + "] @" + imagem.remetente()
                            + " enviou uma imagem: " + imagem.arquivo();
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