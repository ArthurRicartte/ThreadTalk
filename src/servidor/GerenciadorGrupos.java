package servidor;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

// Guarda os grupos e aplica as regras (criar, entrar, sair, listar, enviar mensagem).
// Não depende do ClientHandler: mantém seu próprio mapa nickname -> fluxo de saída.
public final class GerenciadorGrupos {

    private static final ConcurrentHashMap<String, Grupo> grupos = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, DataOutputStream> saidas = new ConcurrentHashMap<>();

    // Protege as operações que alteram a estrutura dos grupos (criar/entrar/sair/remover)
    private static final Object LOCK = new Object();

    private GerenciadorGrupos() {
    }

    // ---------- Envio ----------

    // Escrita sincronizada no stream (o ClientHandler também sincroniza no mesmo objeto ao enviar DMs)
    static boolean enviar(DataOutputStream destino, String msg) {
        try {
            synchronized (destino) {
                destino.writeUTF(msg);
                destino.flush();
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public static void registrarSaida(String nick, DataOutputStream out) {
        saidas.put(nick, out);
    }

    private static void enviarPara(List<String> nicks, String msg, String excluir) {
        for (String nick : nicks) {
            if (nick.equals(excluir)) continue;
            DataOutputStream destino = saidas.get(nick);
            if (destino != null) enviar(destino, msg);
        }
    }

    // ---------- Regras ----------

    public static boolean nomeValido(String nome) {
        return !nome.isEmpty() && !nome.contains(" ")
                && !nome.startsWith("#") && !nome.startsWith("@") && !nome.startsWith("/");
    }

    public static String criar(String nick, String nome) {
        if (!nomeValido(nome)) {
            return "[Servidor] Nome inválido (sem espaços, sem '#', '@' ou '/' no início). Use: /criar nome";
        }
        synchronized (LOCK) {
            if (grupos.containsKey(nome)) {
                return "[Servidor] O grupo '#" + nome + "' já existe.";
            }
            Grupo g = new Grupo(nome);
            g.adicionar(nick);
            grupos.put(nome, g);
        }
        return "[Servidor] Grupo '#" + nome + "' criado. Você já está nele.";
    }

    public static String entrar(String nick, String nome) {
        if (nome.isEmpty()) return "[Servidor] Use: /entrar nome";

        boolean adicionou;
        List<String> membros;
        synchronized (LOCK) {
            Grupo g = grupos.get(nome);
            if (g == null) return "[Servidor] Grupo '#" + nome + "' não existe.";
            adicionou = g.adicionar(nick);
            membros = g.listarMembros();
        }
        if (!adicionou) return "[Servidor] Você já está em '#" + nome + "'.";

        enviarPara(membros, "[#" + nome + "] @" + nick + " entrou no grupo.", nick);
        return "[Servidor] Você entrou em '#" + nome + "'.";
    }

    public static String sair(String nick, String nome) {
        if (nome.isEmpty()) return "[Servidor] Use: /sairgrupo nome";

        List<String> restantes;
        synchronized (LOCK) {
            Grupo g = grupos.get(nome);
            if (g == null || !g.remover(nick)) {
                return "[Servidor] Você não está no grupo '#" + nome + "'.";
            }
            if (g.estaVazio()) grupos.remove(nome);
            restantes = g.listarMembros();
        }
        enviarPara(restantes, "[#" + nome + "] @" + nick + " saiu do grupo.", nick);
        return "[Servidor] Você saiu de '#" + nome + "'.";
    }

    public static String listar(String nick) {
        if (grupos.isEmpty()) return "[Grupos] Nenhum grupo criado ainda. Use /criar nome";

        StringBuilder sb = new StringBuilder("[Grupos] Grupos existentes:");
        for (Grupo g : grupos.values()) {
            sb.append("\n  - #").append(g.getNome()).append(" (").append(g.tamanho()).append(" membros)");
            if (g.contem(nick)) sb.append(" (você está)");
        }
        return sb.toString();
    }

    public static String membros(String nome) {
        if (nome.isEmpty()) return "[Servidor] Use: /membros nome";
        Grupo g = grupos.get(nome);
        if (g == null) return "[Servidor] Grupo '#" + nome + "' não existe.";

        StringBuilder sb = new StringBuilder("[#" + nome + "] Membros:");
        for (String m : g.listarMembros()) sb.append("\n  - @").append(m);
        return sb.toString();
    }

    // Retorna null se a mensagem foi entregue, ou um texto de erro para o remetente
    public static String enviarMensagem(String nick, String nome, String conteudo) {
        Grupo g = grupos.get(nome);
        if (g == null) return "[Servidor] Grupo '#" + nome + "' não existe.";
        if (!g.contem(nick)) {
            return "[Servidor] Você não é membro de '#" + nome + "'. Use /entrar " + nome;
        }
        // Inclui o próprio remetente, que vê a mensagem no grupo
        enviarPara(g.listarMembros(), "[#" + nome + "] @" + nick + ": " + conteudo, null);
        return null;
    }

    // Deve ser chamado quando o usuário desconecta
    public static void removerUsuario(String nick) {
        List<String> gruposParaAvisar = new ArrayList<>();
        synchronized (LOCK) {
            var it = grupos.entrySet().iterator();
            while (it.hasNext()) {
                Grupo g = it.next().getValue();
                if (g.remover(nick)) {
                    if (g.estaVazio()) it.remove();
                    else gruposParaAvisar.add(g.getNome());
                }
            }
        }
        saidas.remove(nick);

        // Avisos fora do lock, para que uma rede lenta não trave as operações de grupo
        for (String nome : gruposParaAvisar) {
            Grupo g = grupos.get(nome);
            if (g != null) {
                enviarPara(g.listarMembros(), "[#" + nome + "] @" + nick + " saiu do grupo.", nick);
            }
        }
    }
}