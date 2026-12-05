package cliente;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/* Envia uma imagem em partes (Fase 3). Cada parte vai como uma mensagem de texto em Base64,
 * então mensagens de texto passam no meio e o chat não trava.
 * O envio roda numa thread separada e o Semaphore deixa no máximo 2 envios ao mesmo tempo.
 */
public class EnviadorImagem {
    public static final int TAMANHO_MAXIMO = 10 * 1024 * 1024; // 10 MB
    private static final int TAMANHO_PARTE = 30 * 1024;        // cabe no limite de 64 KB do writeUTF

    private static final Semaphore enviosAoMesmoTempo = new Semaphore(2);
    private static final AtomicInteger proximoId = new AtomicInteger();

    // Retorna o motivo se a imagem não puder ser enviada, ou null se estiver tudo certo
    public static String validar(String destino, byte[] dados) {
        if (!destino.startsWith("#") && !destino.startsWith("@")) return "Destino inválido. Use #grupo ou @usuario.";
        if (dados.length == 0) return "Arquivo vazio.";
        if (dados.length > TAMANHO_MAXIMO) return "Imagem muito grande (máximo 10 MB).";
        if (!ehImagemAceita(dados)) return "Só é possível enviar imagens PNG, JPEG ou WebP.";
        return null;
    }

    // Confere os primeiros bytes do arquivo (não confia só na extensão)
    public static boolean ehImagemAceita(byte[] inicio) {
        boolean png = inicio.length >= 4 && (inicio[0] & 0xFF) == 0x89 && inicio[1] == 'P' && inicio[2] == 'N' && inicio[3] == 'G';
        boolean jpeg = inicio.length >= 3 && (inicio[0] & 0xFF) == 0xFF && (inicio[1] & 0xFF) == 0xD8 && (inicio[2] & 0xFF) == 0xFF;
        boolean webp = inicio.length >= 12 && inicio[0] == 'R' && inicio[1] == 'I' && inicio[2] == 'F' && inicio[3] == 'F'
                && inicio[8] == 'W' && inicio[9] == 'E' && inicio[10] == 'B' && inicio[11] == 'P';
        return png || jpeg || webp;
    }

    // Começa o envio numa Virtual Thread e volta na hora
    public static void enviarEmSegundoPlano(DataOutputStream out, String destino, String nome, byte[] dados) {
        Thread.startVirtualThread(() -> {
            try {
                enviosAoMesmoTempo.acquire();
                try {
                    enviar(out, destino, nome, dados);
                } finally {
                    enviosAoMesmoTempo.release();
                }
            } catch (InterruptedException | IOException e) {
                System.err.println("[Erro] Falha ao enviar a imagem: " + e.getMessage());
            }
        });
    }

    private static void enviar(DataOutputStream out, String destino, String nome, byte[] dados) throws IOException {
        int id = proximoId.incrementAndGet();
        int partes = (dados.length + TAMANHO_PARTE - 1) / TAMANHO_PARTE;
        String nomeSeguro = nome.replaceAll("[^A-Za-z0-9._-]", "_"); // sem espaços (o protocolo separa por espaço)

        escrever(out, "/img " + destino + " " + id + " " + partes + " " + nomeSeguro);
        for (int n = 0; n < partes; n++) {
            int inicio = n * TAMANHO_PARTE;
            int fim = Math.min(dados.length, inicio + TAMANHO_PARTE);
            String base64 = Base64.getEncoder().encodeToString(Arrays.copyOfRange(dados, inicio, fim));
            escrever(out, "/parte " + destino + " " + id + " " + n + " " + base64);
        }
    }

    // Cada parte é escrita sozinha: entre uma parte e outra, as mensagens de texto conseguem passar
    private static void escrever(DataOutputStream out, String msg) throws IOException {
        synchronized (out) {
            out.writeUTF(msg);
            out.flush();
        }
    }
}
