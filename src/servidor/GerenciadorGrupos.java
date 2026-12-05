package servidor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

// Guarda os grupos e aplica as regras (criar, convidar, aceitar, sair, remover, listar, enviar mensagem).
// Grupos são fechados: só entra quem um administrador convidou. O convite e a resposta aparecem na DM.
public final class GerenciadorGrupos {

    private static final ConcurrentHashMap<String, Grupo> grupos = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, FilaSaida> saidas = new ConcurrentHashMap<>();

    // Protege as operações que alteram a estrutura dos grupos (criar/convidar/aceitar/sair/remover)
    private static final Object LOCK = new Object();

    private GerenciadorGrupos() {
    }

    // ---------- Envio ----------

    public static void registrarSaida(String nick, FilaSaida fila) {
        saidas.put(nick, fila);
    }

    // Coloca a mensagem na fila de cada membro
    private static void enviarPara(List<String> nicks, String msg, String excluir) {
        for (String nick : nicks) {
            if (nick.equals(excluir)) continue;
            FilaSaida destino = saidas.get(nick);
            if (destino != null) destino.enviar(msg);
        }
    }

    // Mensagem no formato de DM entre dois usuários: aparece na conversa direta dos dois
    private static void enviarComoDm(String de, String para, String texto) {
        FilaSaida filaPara = ClientHandler.filaDe(para);
        FilaSaida filaDe = ClientHandler.filaDe(de);
        if (filaPara != null) filaPara.enviar("[DM de @" + de + "]: " + texto);
        if (filaDe != null) filaDe.enviar("[Para @" + para + "]: " + texto);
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
            g.setLider(nick);
            grupos.put(nome, g);
        }
        return "[Servidor] Grupo '#" + nome + "' criado. Você é o líder.";
    }

    // Administrador convida alguém: o convite chega na DM do convidado
    public static String convidar(String nick, String nome, String convidado) {
        if (nome.isEmpty() || convidado.isEmpty()) return "[Servidor] Use: /convidar #grupo usuario";
        if (convidado.equals(nick)) return "[Servidor] Você já está no grupo.";
        if (ClientHandler.filaDe(convidado) == null) {
            return "[Servidor] Usuário '@" + convidado + "' não encontrado ou offline.";
        }
        synchronized (LOCK) {
            Grupo g = grupos.get(nome);
            if (g == null) return "[Servidor] Grupo '#" + nome + "' não existe.";
            if (!g.ehAdmin(nick)) return "[Servidor] Só administradores de '#" + nome + "' podem convidar.";
            if (g.contem(convidado)) return "[Servidor] @" + convidado + " já está em '#" + nome + "'.";
            if (g.temConvite(convidado)) return "[Servidor] @" + convidado + " já tem um convite para '#" + nome + "'.";
            g.convidar(convidado, nick);
        }
        enviarComoDm(nick, convidado, "Convidei você para o grupo #" + nome
                + ". Responda com /aceitar #" + nome + " ou /recusar #" + nome);
        return null;
    }

    public static String aceitar(String nick, String nome) {
        if (nome.isEmpty()) return "[Servidor] Use: /aceitar #grupo";

        String quemConvidou;
        List<String> membros;
        synchronized (LOCK) {
            Grupo g = grupos.get(nome);
            quemConvidou = (g == null) ? null : g.tirarConvite(nick);
            if (quemConvidou == null) return "[Servidor] Você não tem convite para '#" + nome + "'.";
            g.adicionar(nick);
            membros = g.listarMembros();
        }
        enviarComoDm(nick, quemConvidou, "Aceitei o convite para o grupo #" + nome + ".");
        enviarPara(membros, "[#" + nome + "] @" + nick + " entrou no grupo.", nick);
        return "[Servidor] Você entrou em '#" + nome + "'.";
    }

    public static String recusar(String nick, String nome) {
        if (nome.isEmpty()) return "[Servidor] Use: /recusar #grupo";

        String quemConvidou;
        synchronized (LOCK) {
            Grupo g = grupos.get(nome);
            quemConvidou = (g == null) ? null : g.tirarConvite(nick);
        }
        if (quemConvidou == null) return "[Servidor] Você não tem convite para '#" + nome + "'.";
        enviarComoDm(nick, quemConvidou, "Recusei o convite para o grupo #" + nome + ".");
        return null;
    }

    // Administrador remove um membro (só o líder remove administradores; o líder não pode ser removido)
    public static String remover(String nick, String nome, String alvo) {
        if (nome.isEmpty() || alvo.isEmpty()) return "[Servidor] Use: /remover #grupo usuario";
        if (alvo.equals(nick)) return "[Servidor] Para sair do grupo use /sairgrupo #" + nome;

        List<String> membros;
        synchronized (LOCK) {
            Grupo g = grupos.get(nome);
            if (g == null) return "[Servidor] Grupo '#" + nome + "' não existe.";
            if (!g.ehAdmin(nick)) return "[Servidor] Só administradores de '#" + nome + "' podem remover membros.";
            if (!g.contem(alvo)) return "[Servidor] @" + alvo + " não está em '#" + nome + "'.";
            if (alvo.equals(g.getLider())) return "[Servidor] O líder não pode ser removido.";
            if (g.ehAdmin(alvo) && !nick.equals(g.getLider())) {
                return "[Servidor] Só o líder pode remover administradores.";
            }
            g.remover(alvo);
            g.removerAdmin(alvo);
            membros = g.listarMembros();
        }
        FilaSaida filaAlvo = ClientHandler.filaDe(alvo);
        if (filaAlvo != null) filaAlvo.enviar("[Servidor] Você foi removido de '#" + nome + "' por @" + nick + ".");
        enviarPara(membros, "[#" + nome + "] @" + alvo + " foi removido por @" + nick + ".", null);
        return null;
    }

    // Líder dá o cargo de administrador para um membro
    public static String tornarAdmin(String nick, String nome, String alvo) {
        if (nome.isEmpty() || alvo.isEmpty()) return "[Servidor] Use: /admin #grupo usuario";

        List<String> membros;
        synchronized (LOCK) {
            Grupo g = grupos.get(nome);
            if (g == null) return "[Servidor] Grupo '#" + nome + "' não existe.";
            if (!nick.equals(g.getLider())) return "[Servidor] Só o líder de '#" + nome + "' pode escolher administradores.";
            if (!g.contem(alvo)) return "[Servidor] @" + alvo + " não está em '#" + nome + "'.";
            if (!g.tornarAdmin(alvo)) return "[Servidor] @" + alvo + " já é administrador.";
            membros = g.listarMembros();
        }
        enviarPara(membros, "[#" + nome + "] @" + alvo + " agora é administrador.", null);
        return null;
    }

    public static String sair(String nick, String nome) {
        if (nome.isEmpty()) return "[Servidor] Use: /sairgrupo #grupo";

        List<String> restantes;
        String novoLider = null;
        synchronized (LOCK) {
            Grupo g = grupos.get(nome);
            if (g == null || !g.remover(nick)) {
                return "[Servidor] Você não está no grupo '#" + nome + "'.";
            }
            g.removerAdmin(nick);
            if (g.estaVazio()) grupos.remove(nome);
            else if (nick.equals(g.getLider())) novoLider = passarLideranca(g);
            restantes = g.listarMembros();
        }
        enviarPara(restantes, "[#" + nome + "] @" + nick + " saiu do grupo.", nick);
        if (novoLider != null) enviarPara(restantes, "[#" + nome + "] @" + novoLider + " agora é o líder.", null);
        return "[Servidor] Você saiu de '#" + nome + "'.";
    }

    // Quando o líder sai: um administrador vira líder (ou qualquer membro, se não houver administrador).
    // Chamar dentro do synchronized (LOCK).
    private static String passarLideranca(Grupo g) {
        List<String> membros = g.listarMembros();
        String novo = membros.get(0);
        for (String m : membros) {
            if (g.ehAdmin(m)) {
                novo = m;
                break;
            }
        }
        g.setLider(novo);
        return novo;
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
        if (nome.isEmpty()) return "[Servidor] Use: /membros #grupo";
        StringBuilder sb = new StringBuilder("[#" + nome + "] Membros:");
        synchronized (LOCK) {
            Grupo g = grupos.get(nome);
            if (g == null) return "[Servidor] Grupo '#" + nome + "' não existe.";
            for (String m : g.listarMembros()) {
                sb.append("\n  - @").append(m);
                if (m.equals(g.getLider())) sb.append(" (líder)");
                else if (g.ehAdmin(m)) sb.append(" (admin)");
            }
        }
        return sb.toString();
    }

    // Retorna null se a mensagem foi entregue, ou um texto de erro para o remetente
    public static String enviarMensagem(String nick, String nome, String conteudo) {
        Grupo g = grupos.get(nome);
        if (g == null) return "[Servidor] Grupo '#" + nome + "' não existe.";
        if (!g.contem(nick)) {
            return "[Servidor] Você não é membro de '#" + nome + "'.";
        }
        // Inclui o próprio remetente, que vê a mensagem no grupo
        enviarPara(g.listarMembros(), "[#" + nome + "] @" + nick + ": " + conteudo, null);
        return null;
    }

    // Repassa uma mensagem pronta para os outros membros (usado no envio de imagens)
    public static String repassar(String nick, String nome, String msg) {
        Grupo g = grupos.get(nome);
        if (g == null) return "[Servidor] Grupo '#" + nome + "' não existe.";
        if (!g.contem(nick)) return "[Servidor] Você não é membro de '#" + nome + "'.";
        enviarPara(g.listarMembros(), msg, nick);
        return null;
    }

    // Deve ser chamado quando o usuário desconecta
    public static void removerUsuario(String nick) {
        List<String> gruposParaAvisar = new ArrayList<>();
        List<String> novosLideres = new ArrayList<>(); // mesma posição de gruposParaAvisar (null se não mudou)
        synchronized (LOCK) {
            var it = grupos.entrySet().iterator();
            while (it.hasNext()) {
                Grupo g = it.next().getValue();
                g.tirarConvite(nick); // convite pendente não vale mais
                if (g.remover(nick)) {
                    g.removerAdmin(nick);
                    if (g.estaVazio()) {
                        it.remove();
                    } else {
                        gruposParaAvisar.add(g.getNome());
                        novosLideres.add(nick.equals(g.getLider()) ? passarLideranca(g) : null);
                    }
                }
            }
        }
        saidas.remove(nick);

        // Avisos fora do lock, para que uma rede lenta não trave as operações de grupo
        for (int i = 0; i < gruposParaAvisar.size(); i++) {
            String nome = gruposParaAvisar.get(i);
            Grupo g = grupos.get(nome);
            if (g != null) {
                enviarPara(g.listarMembros(), "[#" + nome + "] @" + nick + " saiu do grupo.", nick);
                if (novosLideres.get(i) != null) {
                    enviarPara(g.listarMembros(), "[#" + nome + "] @" + novosLideres.get(i) + " agora é o líder.", null);
                }
            }
        }
    }
}