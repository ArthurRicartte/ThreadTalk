package servidor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// Representa um grupo: um nome e o conjunto (thread-safe) de nicknames dos membros.
// Só entra quem for convidado por um administrador. Quem cria o grupo é o líder (e também administrador).
public class Grupo {
    private final String nome;
    private final Set<String> membros = ConcurrentHashMap.newKeySet();
    private final Set<String> admins = ConcurrentHashMap.newKeySet();
    private final Map<String, String> convites = new ConcurrentHashMap<>(); // convidado -> quem convidou
    private String lider;

    public Grupo(String nome) {
        this.nome = nome;
    }

    public String getNome() {
        return nome;
    }

    public boolean adicionar(String nick) {
        return membros.add(nick);
    }

    public boolean remover(String nick) {
        return membros.remove(nick);
    }

    public boolean contem(String nick) {
        return membros.contains(nick);
    }

    public boolean estaVazio() {
        return membros.isEmpty();
    }

    public int tamanho() {
        return membros.size();
    }

    // Cópia dos membros, segura para percorrer enquanto o grupo muda
    public List<String> listarMembros() {
        return new ArrayList<>(membros);
    }

    // ---------- Líder e administradores ----------

    public String getLider() {
        return lider;
    }

    public void setLider(String nick) {
        lider = nick;
        admins.add(nick);
    }

    public boolean ehAdmin(String nick) {
        return admins.contains(nick);
    }

    public boolean tornarAdmin(String nick) {
        return admins.add(nick);
    }

    public void removerAdmin(String nick) {
        admins.remove(nick);
    }

    // ---------- Convites ----------

    public boolean temConvite(String nick) {
        return convites.containsKey(nick);
    }

    public void convidar(String convidado, String quemConvidou) {
        convites.put(convidado, quemConvidou);
    }

    // Tira o convite e retorna quem convidou (ou null se não tinha convite)
    public String tirarConvite(String convidado) {
        return convites.remove(convidado);
    }
}