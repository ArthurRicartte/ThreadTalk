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

/* Junta as partes das imagens recebidas e salva em ~/Downloads/ThreadTalk (Fase 3).
 * Cada conexão tem o seu, usado só pela thread que lê do servidor.
 */
public class RecebedorImagem {
    public static final Path PASTA = Path.of(System.getProperty("user.home"), "Downloads", "ThreadTalk");
    private static final int MAX_PARTES = 400;

    // Imagem completa: em qual conversa apareceu, quem mandou e onde foi salva
    public record Imagem(String conversa, String remetente, Path arquivo) {
    }

    // Imagem que ainda está chegando
    private static class Recebendo {
        String conversa, remetente, nome;
        int partes;
        int proxima = 0;
        Path temporario;
        OutputStream arquivo;
    }

    private final Map<String, Recebendo> recebendo = new HashMap<>();

    public static boolean ehImagem(String msg) {
        return msg.startsWith("[IMG] ") || msg.startsWith("[PARTE] ");
    }

    // Trata uma mensagem [IMG] ou [PARTE]. Retorna a imagem quando a última parte chega, senão null.
    public Imagem receber(String msg) {
        try {
            if (msg.startsWith("[IMG] ")) {
                // [IMG] <conversa> <remetente> <id> <partes> <nome>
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
                Recebendo antiga = recebendo.put(p[2] + " " + p[3], r);
                if (antiga != null) descartar(antiga);
                return null;
            }

            // [PARTE] <remetente> <id> <n> <base64>
            String[] p = msg.split(" ", 5);
            String chave = p[1] + " " + p[2];
            Recebendo r = recebendo.get(chave);
            if (r == null) return null; // parte de uma imagem que não vimos começar

            if (Integer.parseInt(p[3]) != r.proxima) { // parte fora de ordem: descarta a imagem
                recebendo.remove(chave);
                descartar(r);
                return null;
            }
            r.arquivo.write(Base64.getDecoder().decode(p[4]));
            r.proxima++;
            if (r.proxima < r.partes) return null;

            // Chegou a última parte
            r.arquivo.close();
            recebendo.remove(chave);
            if (!comecaComoImagem(r.temporario)) {
                Files.deleteIfExists(r.temporario);
                return null;
            }
            Path destino = nomeLivre(r.nome);
            Files.move(r.temporario, destino);
            return new Imagem(r.conversa, r.remetente, destino);

        } catch (IOException | RuntimeException e) {
            return null; // mensagem com defeito: ignora
        }
    }

    // Apaga as imagens que não terminaram de chegar (chamar quando a conexão acabar)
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

    private static boolean comecaComoImagem(Path arquivo) throws IOException {
        try (InputStream in = Files.newInputStream(arquivo)) {
            return EnviadorImagem.ehImagemAceita(in.readNBytes(12));
        }
    }

    // Nome do arquivo sem caracteres perigosos e sem sobrescrever outro: foto.png, foto (1).png, ...
    private static Path nomeLivre(String nome) {
        nome = nome.replaceAll("[^A-Za-z0-9._-]", "_");
        if (!nome.matches("(?i).+\\.(png|jpe?g|webp)")) nome = nome + ".png";
        int ponto = nome.lastIndexOf('.');
        String base = nome.substring(0, ponto);
        String extensao = nome.substring(ponto);

        Path destino = PASTA.resolve(nome);
        for (int i = 1; Files.exists(destino); i++) {
            destino = PASTA.resolve(base + " (" + i + ")" + extensao);
        }
        return destino;
    }
}
