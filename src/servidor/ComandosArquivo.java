package servidor;

/* Envio de arquivos: imagem, áudio ou vídeo (Fases 3 e 4). O arquivo chega em partes (texto em Base64)
 * e o servidor só repassa cada parte, na ordem em que chegou.
 *   /arq   <#grupo|@usuario> <id> <partes> <nome>   -> avisa que um arquivo vai chegar
 *   /parte <#grupo|@usuario> <id> <n> <base64>      -> uma parte do arquivo
 * Os destinatários recebem:
 *   [ARQ] <conversa> <remetente> <id> <partes> <nome>
 *   [PARTE] <remetente> <id> <n> <base64>
 */
public final class ComandosArquivo {
    public static final int MAX_PARTES = 1800; // ~50 MB com partes de 30 KB

    private ComandosArquivo() {
    }

    // Retorna true se a entrada era de arquivo
    public static boolean tratar(String entrada, String nick, FilaSaida fila) {
        boolean inicio = entrada.startsWith("/arq ");
        boolean parte = entrada.startsWith("/parte ");
        if (!inicio && !parte) return false;

        String[] p = entrada.split(" ", 5);
        if (p.length < 5) {
            fila.enviar("[Servidor] Formato inválido para envio de arquivo.");
            return true;
        }
        String destino = p[1];

        String msg;
        if (inicio) {
            int partes;
            try {
                partes = Integer.parseInt(p[3]);
            } catch (NumberFormatException e) {
                partes = -1;
            }
            if (partes < 1 || partes > MAX_PARTES) {
                fila.enviar("[Servidor] Arquivo inválido ou muito grande.");
                return true;
            }
            // Na DM, quem recebe vê o arquivo na conversa com o remetente
            String conversa = destino.startsWith("@") ? "@" + nick : destino;
            msg = "[ARQ] " + conversa + " " + nick + " " + p[2] + " " + partes + " " + p[4];
        } else {
            msg = "[PARTE] " + nick + " " + p[2] + " " + p[3] + " " + p[4];
        }

        String erro = repassar(nick, destino, msg);
        if (erro != null && inicio) fila.enviar(erro); // avisa o erro só uma vez, no início
        return true;
    }

    private static String repassar(String nick, String destino, String msg) {
        if (destino.startsWith("#")) {
            return GerenciadorGrupos.repassar(nick, destino.substring(1), msg);
        }
        if (destino.startsWith("@")) {
            FilaSaida filaDestino = ClientHandler.filaDe(destino.substring(1));
            if (filaDestino == null) return "[Servidor] Usuário '" + destino + "' não encontrado ou offline.";
            if (!filaDestino.enviar(msg)) return "[Servidor] Não foi possível entregar o arquivo para '" + destino + "'.";
            return null;
        }
        return "[Servidor] Destino inválido. Use #grupo ou @usuario.";
    }
}
