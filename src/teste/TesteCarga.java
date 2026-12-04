package teste;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/* Teste de carga do servidor (etapa 2.3).
 *
 * Com o Servidor rodando: N clientes conectam (uma Virtual Thread por cliente), todos entram no grupo #carga
 * e cada um manda M mensagens ao mesmo tempo. Cada cliente deve receber N * M mensagens do grupo.
 * No final mostra o tempo e se alguma mensagem se perdeu.
 *
 * Argumentos opcionais: [clientes] [mensagensPorCliente] [host] [porta]   (padrão: 200 20 localhost 4444)
 */
public class TesteCarga {

    public static void main(String[] args) throws Exception {
        int clientes = args.length > 0 ? Integer.parseInt(args[0]) : 200;
        int mensagens = args.length > 1 ? Integer.parseInt(args[1]) : 20;
        String host = args.length > 2 ? args[2] : "localhost";
        int porta = args.length > 3 ? Integer.parseInt(args[3]) : 4444;
        String grupo = "carga" + System.currentTimeMillis() % 10000; // nome novo a cada execução

        System.out.println("Teste de carga: " + clientes + " clientes, " + mensagens + " mensagens cada, grupo #" + grupo);

        Socket[] sockets = new Socket[clientes];
        DataInputStream[] ins = new DataInputStream[clientes];
        DataOutputStream[] outs = new DataOutputStream[clientes];

        // ---------- Fase 1: todos conectam e entram no grupo ao mesmo tempo ----------
        long inicio = System.currentTimeMillis();
        AtomicInteger falhasConexao = new AtomicInteger();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < clientes; i++) {
            final int id = i;
            threads.add(Thread.ofVirtual().start(() -> {
                try {
                    Socket s = new Socket(host, porta);
                    s.setSoTimeout(15000); // se algo travar, o teste falha em vez de esperar para sempre
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    DataOutputStream out = new DataOutputStream(s.getOutputStream());

                    in.readUTF();                  // NICK_REQ
                    out.writeUTF("teste" + id);
                    out.flush();
                    in.readUTF();                  // Bem-vindo

                    // O primeiro cria o grupo; os outros esperam ele existir e entram
                    if (id == 0) {
                        out.writeUTF("/criar " + grupo);
                        out.flush();
                        esperar(in, "criado");
                    }
                    sockets[id] = s;
                    ins[id] = in;
                    outs[id] = out;
                } catch (IOException e) {
                    falhasConexao.incrementAndGet();
                }
            }));
            if (i == 0) threads.get(0).join(); // garante que o grupo foi criado antes dos outros entrarem
        }
        for (Thread t : threads) t.join();

        threads.clear();
        for (int i = 1; i < clientes; i++) {
            final int id = i;
            threads.add(Thread.ofVirtual().start(() -> {
                try {
                    outs[id].writeUTF("/entrar " + grupo);
                    outs[id].flush();
                    esperar(ins[id], "Você entrou");
                } catch (IOException | NullPointerException e) {
                    falhasConexao.incrementAndGet();
                }
            }));
        }
        for (Thread t : threads) t.join();

        long conectados = System.currentTimeMillis();
        System.out.println("Fase 1: " + (clientes - falhasConexao.get()) + " clientes conectados e no grupo em "
                + (conectados - inicio) + " ms");
        if (falhasConexao.get() > 0) {
            System.out.println("RESULTADO: FALHOU (" + falhasConexao.get() + " clientes não conseguiram entrar)");
            System.exit(1);
        }

        // ---------- Fase 2: todos mandam mensagens no grupo ao mesmo tempo ----------
        int esperadasPorCliente = clientes * mensagens;
        AtomicInteger recebidas = new AtomicInteger();
        AtomicInteger clientesCompletos = new AtomicInteger();
        String prefixo = "[#" + grupo + "] @";

        threads.clear();
        for (int i = 0; i < clientes; i++) {
            final int id = i;
            // Cada cliente tem uma thread que lê e outra que envia (como o cliente de verdade)
            threads.add(Thread.ofVirtual().start(() -> {
                Thread envio = Thread.ofVirtual().start(() -> {
                    try {
                        for (int m = 0; m < mensagens; m++) {
                            outs[id].writeUTF("#" + grupo + " mensagem " + m + " do cliente " + id);
                            outs[id].flush();
                        }
                    } catch (IOException ignored) {
                    }
                });
                int minhas = 0;
                try {
                    while (minhas < esperadasPorCliente) {
                        String msg = ins[id].readUTF();
                        if (msg.startsWith(prefixo) && msg.contains(": mensagem ")) {
                            minhas++;
                            recebidas.incrementAndGet();
                        }
                    }
                    clientesCompletos.incrementAndGet();
                } catch (IOException e) {
                    // tempo esgotado ou conexão caiu: este cliente não recebeu tudo
                }
                try {
                    envio.join();
                } catch (InterruptedException ignored) {
                }
            }));
        }
        for (Thread t : threads) t.join();
        long fim = System.currentTimeMillis();

        // ---------- Resultado ----------
        long totalEsperado = (long) clientes * esperadasPorCliente;
        double segundos = (fim - conectados) / 1000.0;
        System.out.println("Fase 2: " + recebidas.get() + " de " + totalEsperado + " entregas em " + segundos + " s ("
                + Math.round(recebidas.get() / segundos) + " mensagens entregues por segundo)");

        for (Socket s : sockets) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }

        if (clientesCompletos.get() == clientes) {
            System.out.println("RESULTADO: OK, todos os clientes receberam todas as mensagens.");
        } else {
            System.out.println("RESULTADO: FALHOU, " + (clientes - clientesCompletos.get()) + " clientes não receberam tudo.");
            System.exit(1);
        }
    }

    // Lê mensagens até chegar uma que contenha o texto (ignora avisos como "fulano entrou no grupo")
    private static void esperar(DataInputStream in, String texto) throws IOException {
        while (!in.readUTF().contains(texto)) {
        }
    }
}
