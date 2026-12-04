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

        // Comandos: /criar, /entrar, /sairgrupo, /membros, /grupos
        String[] partes = entrada.split(" ", 2);
        String cmd = partes[0].toLowerCase();
        String arg = partes.length > 1 ? partes[1].trim() : "";

        String resposta;
        switch (cmd) {
            case "/criar"     -> resposta = GerenciadorGrupos.criar(nick, arg);
            case "/entrar"    -> resposta = GerenciadorGrupos.entrar(nick, arg);
            case "/sairgrupo" -> resposta = GerenciadorGrupos.sair(nick, arg);
            case "/membros"   -> resposta = GerenciadorGrupos.membros(arg);
            case "/grupos"    -> resposta = GerenciadorGrupos.listar(nick);
            default -> {
                return false; // comando que não é de grupo: deixa o ClientHandler decidir
            }
        }
        fila.enviar(resposta);
        return true;
    }
}