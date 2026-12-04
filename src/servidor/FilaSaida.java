package servidor;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/* Fila de saída de UM cliente: problema do produtor-consumidor com buffer limitado (monitor com Lock + Condition).
 *
 *  - Produtores: as threads de qualquer usuário que mandam algo para este cliente (DM, mensagem de grupo, respostas).
 *    Elas só colocam a mensagem no buffer e voltam, sem escrever na rede de outra pessoa.
 *  - Consumidor: uma Virtual Thread só deste cliente, a ÚNICA que escreve no socket
 *    (por isso as mensagens nunca se misturam no stream).
 *
 * Buffer cheio: o produtor espera (naoCheia) até abrir espaço, o que segura quem manda rápido demais no ritmo de quem
 * recebe (controle de fluxo). Mas a espera tem limite: se o buffer continua cheio depois de ESPERA_MAXIMA_MS, o cliente
 * parou de ler (programa travado, rede caiu...) e é desconectado, para não travar as threads dos outros usuários.
 *
 * Usamos ReentrantLock + Condition em vez de synchronized + wait(): no Java 21 uma Virtual Thread parada em wait()
 * dentro de synchronized fica "presa" (pinning) à thread do sistema; com Condition.await() isso não acontece.
 */
public class FilaSaida {
    private static final int CAPACIDADE = 1000;          // mensagens
    private static final long ESPERA_MAXIMA_MS = 5000;   // quanto um produtor espera por espaço no buffer

    private final String[] buffer = new String[CAPACIDADE];
    private int inicio = 0;      // posição da próxima mensagem a sair
    private int fim = 0;         // próxima posição livre
    private int quantidade = 0;
    private boolean fechada = false;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition naoVazia = lock.newCondition(); // a escritora espera aqui quando não há o que enviar
    private final Condition naoCheia = lock.newCondition(); // os produtores esperam aqui quando o buffer está cheio

    private final Socket socket;
    private final DataOutputStream out;
    private final Thread escritora;

    public FilaSaida(Socket socket, DataOutputStream out) {
        this.socket = socket;
        this.out = out;
        this.escritora = Thread.ofVirtual().unstarted(this::escrever);
    }

    public void iniciar() {
        escritora.start();
    }

    // Produtor: coloca a mensagem no buffer. Retorna false se o cliente não pode mais receber.
    public boolean enviar(String msg) {
        lock.lock();
        try {
            long restante = TimeUnit.MILLISECONDS.toNanos(ESPERA_MAXIMA_MS);
            while (quantidade == CAPACIDADE && !fechada && restante > 0) {
                restante = naoCheia.awaitNanos(restante); // espera a escritora liberar espaço (com tempo-limite)
            }
            if (fechada) return false;
            if (quantidade < CAPACIDADE) {
                buffer[fim] = msg;
                fim = (fim + 1) % CAPACIDADE;
                quantidade++;
                naoVazia.signal(); // acorda a thread escritora se ela estiver esperando
                return true;
            }
            // Esperou o tempo todo e o buffer continua cheio: o cliente não está lendo
            fechada = true;
            naoCheia.signalAll(); // outros produtores esperando também desistem
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            lock.unlock();
        }
        System.out.println("[!] Cliente parou de ler as mensagens (fila cheia): desconectando.");
        fecharSocket(); // o readUTF do ClientHandler falha e ele faz a limpeza normal
        return false;
    }

    // Consumidor: espera enquanto o buffer está vazio. Retorna null quando a fila foi fechada e não sobrou nada.
    private String retirar() throws InterruptedException {
        lock.lock();
        try {
            while (quantidade == 0 && !fechada) {
                naoVazia.await();
            }
            if (quantidade == 0) return null;
            String msg = buffer[inicio];
            buffer[inicio] = null;
            inicio = (inicio + 1) % CAPACIDADE;
            quantidade--;
            naoCheia.signal(); // abriu espaço: acorda um produtor que estava esperando
            return msg;
        } finally {
            lock.unlock();
        }
    }

    // Corpo da thread escritora: tira do buffer e escreve no socket, uma mensagem por vez
    private void escrever() {
        try {
            String msg;
            while ((msg = retirar()) != null) {
                out.writeUTF(msg);
                out.flush();
            }
        } catch (IOException | InterruptedException e) {
            fecharSocket(); // conexão caiu: derruba também a leitura do ClientHandler
        }
    }

    // Chamado pelo ClientHandler quando o usuário sai: não aceita mais mensagens, espera a escritora entregar
    // o que já estava no buffer (ex.: "Desconectado.") e fecha o socket.
    public void encerrar() {
        lock.lock();
        try {
            fechada = true;
            naoVazia.signal();
            naoCheia.signalAll();
        } finally {
            lock.unlock();
        }
        try {
            escritora.join(2000); // no máximo 2 s: se o cliente não está lendo, fechar o socket destrava a escrita
        } catch (InterruptedException ignored) {
        }
        fecharSocket();
    }

    private void fecharSocket() {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
