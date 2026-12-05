package servidor;

// Interpreta o texto digitado pelo cliente quando ele se refere a grupos.
// Retorna true se tratou a entrada (o ClientHandler deve fazer 'continue'),
// ou false se não era algo de grupo (o ClientHandler segue o fluxo normal).
public final class ComandosGrupo {

    private ComandosGrupo() {
    }

    public static boolean tratar(String entrada, String nick, FilaSaida fila) {
        boolean mensagemGrupo = entrada.startsWith("#");
        boolean comando = entrada.startsWith("/");
        if (!mensagemGrupo && !comando) return false;

        // Guarda a fila de saída deste usuário para poder entregar mensagens de grupo a ele
        GerenciadorGrupos.registrarSaida(nick, fila);

        // Mensagem de grupo: #grupo texto
        if (mensagemGrupo) {
            int espacoIndex = entrada.indexOf(' ');
            if (espacoIndex == -1 || espacoIndex == 1) {
                fila.enviar("[Servidor] Formato inválido. Use: #grupo sua mensagem");
                return true;
            }
            String nome = entrada.substring(1, espacoIndex);
            String conteudo = entrada.substring(espacoIndex + 1);
            String erro = GerenciadorGrupos.enviarMensagem(nick, nome, conteudo);
            if (erro != null) fila.enviar(erro);
            return true;
        }

        // Comandos: /criar, /convidar, /aceitar, /recusar, /remover, /admin, /sairgrupo, /membros, /grupos
        String[] partes = entrada.trim().split(" +");
        String cmd = partes[0].toLowerCase();
        String grupo = partes.length > 1 ? semPrefixo(partes[1], "#") : ""; // aceita "pcd" ou "#pcd"
        String usuario = partes.length > 2 ? semPrefixo(partes[2], "@") : ""; // aceita "bia" ou "@bia"

        String resposta;
        switch (cmd) {
            case "/criar"     -> resposta = GerenciadorGrupos.criar(nick, grupo);
            case "/convidar"  -> resposta = GerenciadorGrupos.convidar(nick, grupo, usuario);
            case "/aceitar"   -> resposta = GerenciadorGrupos.aceitar(nick, grupo);
            case "/recusar"   -> resposta = GerenciadorGrupos.recusar(nick, grupo);
            case "/remover"   -> resposta = GerenciadorGrupos.remover(nick, grupo, usuario);
            case "/admin"     -> resposta = GerenciadorGrupos.tornarAdmin(nick, grupo, usuario);
            case "/sairgrupo", "/sair" -> resposta = GerenciadorGrupos.sair(nick, grupo);
            case "/membros"   -> resposta = GerenciadorGrupos.membros(grupo);
            case "/grupos"    -> resposta = GerenciadorGrupos.listar(nick);
            case "/entrar"    -> resposta = "[Servidor] Os grupos são fechados: só entra quem um administrador convidar.";
            default -> {
                return false; // comando que não é de grupo: deixa o ClientHandler decidir
            }
        }
        if (resposta != null) fila.enviar(resposta); // null = os avisos já foram enviados
        return true;
    }

    private static String semPrefixo(String texto, String prefixo) {
        return texto.startsWith(prefixo) ? texto.substring(prefixo.length()) : texto;
    }
}