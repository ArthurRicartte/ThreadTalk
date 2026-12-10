package servidor;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/* Fila de mensagens que vão para UM cliente (produtor-consumidor com buffer limitado).
 * Produtores: quem manda mensagem para esse cliente, só coloca na fila.
 * Consumidor: uma thread do cliente que tira da fila e escreve no socket (só ela escreve nele).
 * Se a fila ficar cheia por muito tempo, o cliente parou de ler e é desconectado.
 * Usamos Lock + Condition em vez de synchronized + wait() para evitar o pinning das Virtual Threads no Java 21.
 */
public class FilaSaida {
    private static final int CAPACIDADE = 1000;
    private static final long ESPERA_MAXIMA_MS = 5000;

    private final String[] buffer = new String[CAPACIDADE];
    private int inicio = 0;
    private int fim = 0;
    private int quantidade = 0;
    private boolean fechada = false;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition naoVazia = lock.newCondition();
    private final Condition naoCheia = lock.newCondition();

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

    // Produtor: coloca a mensagem na fila. Retorna false se não deu para entregar
    public boolean enviar(String msg) {
        lock.lock();
        try {
            long restante = TimeUnit.MILLISECONDS.toNanos(ESPERA_MAXIMA_MS);
            while (quantidade == CAPACIDADE && !fechada && restante > 0) {
                restante = naoCheia.awaitNanos(restante); // fila cheia: espera abrir espaço
            }
            if (fechada) return false;
            if (quantidade < CAPACIDADE) {
                buffer[fim] = msg;
                fim = (fim + 1) % CAPACIDADE;
                quantidade++;
                naoVazia.signal();
                return true;
            }
            // Continua cheia depois da espera: o cliente não está lendo
            fechada = true;
            naoCheia.signalAll();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            lock.unlock();
        }
        System.out.println("[!] Cliente parou de ler as mensagens (fila cheia): desconectando.");
        fecharSocket();
        return false;
    }

    // Consumidor: espera enquanto a fila está vazia. Retorna null quando a fila foi fechada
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
            naoCheia.signal();
            return msg;
        } finally {
            lock.unlock();
        }
    }

    // Thread escritora: tira da fila e escreve no socket
    private void escrever() {
        try {
            String msg;
            while ((msg = retirar()) != null) {
                out.writeUTF(msg);
                out.flush();
            }
        } catch (IOException | InterruptedException e) {
            fecharSocket();
        }
    }

    // Quando o usuário sai: entrega o que sobrou na fila e fecha o socket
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
            escritora.join(2000);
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
