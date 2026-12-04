package servidor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// Representa um grupo: um nome e o conjunto (thread-safe) de nicknames dos membros
public class Grupo {
    private final String nome;
    private final Set<String> membros = ConcurrentHashMap.newKeySet();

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
}