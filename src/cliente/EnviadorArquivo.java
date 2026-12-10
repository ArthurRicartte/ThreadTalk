package cliente;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/* Envia um arquivo (imagem, áudio ou vídeo) em partes (Fases 3 e 4). Cada parte vai como uma
 * mensagem de texto em Base64, então mensagens de texto passam no meio e o chat não trava.
 * O envio roda numa thread separada e o Semaphore deixa no máximo 2 envios ao mesmo tempo.
 */
public class EnviadorArquivo {
    public static final int TAMANHO_MAXIMO = 50 * 1024 * 1024; // 50 MB
    private static final int TAMANHO_PARTE = 30 * 1024;        // cabe no limite de 64 KB do writeUTF

    private static final Semaphore enviosAoMesmoTempo = new Semaphore(2);
    private static final AtomicInteger proximoId = new AtomicInteger();

    // Retorna o motivo se o arquivo não puder ser enviado, ou null se estiver tudo certo
    public static String validar(String destino, byte[] dados) {
        if (!destino.startsWith("#") && !destino.startsWith("@")) return "Destino inválido. Use #grupo ou @usuario.";
        if (dados.length == 0) return "Arquivo vazio.";
        if (dados.length > TAMANHO_MAXIMO) return "Arquivo muito grande (máximo 50 MB).";
        if (extensao(dados) == null) return "Só é possível enviar imagem (PNG, JPEG, WebP), áudio (MP3, WAV) ou vídeo (MP4).";
        return null;
    }

    // Descobre o formato pelos primeiros bytes do arquivo (não confia só na extensão do nome).
    // Retorna ".png", ".jpg", ".webp", ".mp3", ".wav", ".mp4" ou null se não for aceito.
    public static String extensao(byte[] b) {
        if (b.length < 12) return null;
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return ".png";
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return ".jpg";
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F') {
            if (b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return ".webp";
            if (b[8] == 'W' && b[9] == 'A' && b[10] == 'V' && b[11] == 'E') return ".wav";
        }
        if (b[0] == 'I' && b[1] == 'D' && b[2] == '3') return ".mp3";                   // MP3 com etiqueta ID3
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xE0) == 0xE0) return ".mp3";             // MP3 sem etiqueta
        if (b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') return ".mp4";
        return null;
    }

    // "imagem", "audio" ou "video", a partir da extensão
    public static String tipo(String extensao) {
        return switch (extensao) {
            case ".mp3", ".wav" -> "audio";
            case ".mp4" -> "video";
            default -> "imagem";
        };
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
                System.err.println("[Erro] Falha ao enviar o arquivo: " + e.getMessage());
            }
        });
    }

    private static void enviar(DataOutputStream out, String destino, String nome, byte[] dados) throws IOException {
        int id = proximoId.incrementAndGet();
        int partes = (dados.length + TAMANHO_PARTE - 1) / TAMANHO_PARTE;
        String nomeSeguro = nome.replaceAll("[^A-Za-z0-9._-]", "_"); // sem espaços (o protocolo separa por espaço)

        escrever(out, "/arq " + destino + " " + id + " " + partes + " " + nomeSeguro);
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
