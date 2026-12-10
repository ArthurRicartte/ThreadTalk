package cliente;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/* Junta as partes dos arquivos recebidos (imagem, áudio ou vídeo) e salva em ~/Downloads/ThreadTalk.
 * Cada conexão tem o seu, usado só pela thread que lê do servidor.
 */
public class RecebedorArquivo {
    public static final Path PASTA = Path.of(System.getProperty("user.home"), "Downloads", "ThreadTalk");
    private static final int MAX_PARTES = 1800; // ~50 MB com partes de 30 KB

    // Arquivo completo: em qual conversa apareceu, quem mandou, onde foi salvo e o tipo (imagem, audio ou video)
    public record Arquivo(String conversa, String remetente, Path caminho, String tipo) {
    }

    // Arquivo que ainda está chegando
    private static class Recebendo {
        String conversa, remetente, nome;
        int partes;
        int proxima = 0;
        Path temporario;
        OutputStream arquivo;
    }

    private final Map<String, Recebendo> recebendo = new HashMap<>();

    public static boolean ehArquivo(String msg) {
        return msg.startsWith("[ARQ] ") || msg.startsWith("[PARTE] ");
    }

    // Trata uma mensagem [ARQ] ou [PARTE]. Retorna o arquivo quando a última parte chega, senão null.
    public Arquivo receber(String msg) {
        try {
            if (msg.startsWith("[ARQ] ")) {
                // [ARQ] <conversa> <remetente> <id> <partes> <nome>
                String[] p = msg.split(" ", 6);
                Recebendo r = new Recebendo();
                r.conversa = p[1];
                r.remetente = p[2];
                r.partes = Integer.parseInt(p[4]);
                r.nome = p[5];
                if (r.partes < 1 || r.partes > MAX_PARTES) return null;

                Files.createDirectories(PASTA);
                r.temporario = Files.createTempFile(PASTA, "recebendo-", ".parcial");
                r.arquivo = Files.newOutputStream(r.temporario);
                Recebendo antigo = recebendo.put(p[2] + " " + p[3], r);
                if (antigo != null) descartar(antigo);
                return null;
            }

            // [PARTE] <remetente> <id> <n> <base64>
            String[] p = msg.split(" ", 5);
            String chave = p[1] + " " + p[2];
            Recebendo r = recebendo.get(chave);
            if (r == null) return null; // parte de um arquivo que não vimos começar

            if (Integer.parseInt(p[3]) != r.proxima) { // parte fora de ordem: descarta o arquivo
                recebendo.remove(chave);
                descartar(r);
                return null;
            }
            r.arquivo.write(Base64.getDecoder().decode(p[4]));
            r.proxima++;
            if (r.proxima < r.partes) return null;

            // Chegou a última parte: confere o formato pelos primeiros bytes
            r.arquivo.close();
            recebendo.remove(chave);
            String extensao;
            try (InputStream in = Files.newInputStream(r.temporario)) {
                extensao = EnviadorArquivo.extensao(in.readNBytes(12));
            }
            if (extensao == null) {
                Files.deleteIfExists(r.temporario);
                return null;
            }
            Path destino = nomeLivre(r.nome, extensao);
            Files.move(r.temporario, destino);
            return new Arquivo(r.conversa, r.remetente, destino, EnviadorArquivo.tipo(extensao));

        } catch (IOException | RuntimeException e) {
            return null; // mensagem com defeito: ignora
        }
    }

    // Apaga os arquivos que não terminaram de chegar (chamar quando a conexão acabar)
    public void fechar() {
        for (Recebendo r : new ArrayList<>(recebendo.values())) descartar(r);
        recebendo.clear();
    }

    private void descartar(Recebendo r) {
        try {
            r.arquivo.close();
            Files.deleteIfExists(r.temporario);
        } catch (IOException ignored) {
        }
    }

    // Nome sem caracteres perigosos, com a extensão do formato real e sem sobrescrever outro: musica.mp3, musica (1).mp3, ...
    private static Path nomeLivre(String nome, String extensao) {
        nome = nome.replaceAll("[^A-Za-z0-9._-]", "_");
        int ponto = nome.lastIndexOf('.');
        String base = ponto > 0 ? nome.substring(0, ponto) : nome;
        if (base.isEmpty()) base = "arquivo";

        Path destino = PASTA.resolve(base + extensao);
        for (int i = 1; Files.exists(destino); i++) {
            destino = PASTA.resolve(base + " (" + i + ")" + extensao);
        }
        return destino;
    }
}
