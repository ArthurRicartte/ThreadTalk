package teste;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/* Teste de carga (etapa 2.3). Com o Servidor rodando, N clientes entram no mesmo grupo
 * e cada um manda M mensagens ao mesmo tempo. Cada cliente tem que receber N * M mensagens.
 * Argumentos: [clientes] [mensagensPorCliente] [host] [porta]  (padrão: 200 20 localhost 4444)
 */
public class TesteCarga {

    public static void main(String[] args) throws Exception {
        int clientes = args.length > 0 ? Integer.parseInt(args[0]) : 200;
        int mensagens = args.length > 1 ? Integer.parseInt(args[1]) : 20;
        String host = args.length > 2 ? args[2] : "localhost";
        int porta = args.length > 3 ? Integer.parseInt(args[3]) : 4444;
        String grupo = "carga" + System.currentTimeMillis() % 10000;

        System.out.println("Teste de carga: " + clientes + " clientes, " + mensagens + " mensagens cada, grupo #" + grupo);

        Socket[] sockets = new Socket[clientes];
        DataInputStream[] ins = new DataInputStream[clientes];
        DataOutputStream[] outs = new DataOutputStream[clientes];

        // Fase 1: todos conectam e entram no grupo (por convite)
        long inicio = System.currentTimeMillis();
        AtomicInteger falhasConexao = new AtomicInteger();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < clientes; i++) {
            final int id = i;
            threads.add(Thread.ofVirtual().start(() -> {
                try {
                    Socket s = new Socket(host, porta);
                    s.setSoTimeout(15000); // para o teste não travar para sempre
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    DataOutputStream out = new DataOutputStream(s.getOutputStream());

                    in.readUTF();                  // NICK_REQ
                    out.writeUTF("teste" + id);
                    out.flush();
                    in.readUTF();                  // Bem-vindo

                    // O primeiro cria o grupo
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
            if (i == 0) threads.get(0).join(); // espera o grupo ser criado
        }
        for (Thread t : threads) t.join();
        if (falhasConexao.get() > 0) {
            System.out.println("RESULTADO: FALHOU (" + falhasConexao.get() + " clientes não conseguiram conectar)");
            System.exit(1);
        }

        // O primeiro convida todos; cada um espera o convite chegar na DM e aceita
        threads.clear();
        Thread leituraLider = Thread.ofVirtual().start(() -> {
            try { // o líder lê as respostas enquanto os outros entram, para a fila dele não encher
                int entraram = 0;
                while (entraram < clientes - 1) {
                    if (ins[0].readUTF().contains("entrou no grupo")) entraram++;
                }
            } catch (IOException e) {
                falhasConexao.incrementAndGet();
            }
        });
        for (int i = 1; i < clientes; i++) {
            final int id = i;
            threads.add(Thread.ofVirtual().start(() -> {
                try {
                    esperar(ins[id], "/aceitar");
                    outs[id].writeUTF("/aceitar " + grupo);
                    outs[id].flush();
                    esperar(ins[id], "Você entrou");
                } catch (IOException e) {
                    falhasConexao.incrementAndGet();
                }
            }));
        }
        for (int i = 1; i < clientes; i++) {
            outs[0].writeUTF("/convidar " + grupo + " teste" + i);
            outs[0].flush();
        }
        for (Thread t : threads) t.join();
        leituraLider.join();

        long conectados = System.currentTimeMillis();
        System.out.println("Fase 1: " + (clientes - falhasConexao.get()) + " clientes conectados e no grupo em "
                + (conectados - inicio) + " ms");
        if (falhasConexao.get() > 0) {
            System.out.println("RESULTADO: FALHOU (" + falhasConexao.get() + " clientes não conseguiram entrar)");
            System.exit(1);
        }

        // Fase 2: todos mandam mensagens ao mesmo tempo
        int esperadasPorCliente = clientes * mensagens;
        AtomicInteger recebidas = new AtomicInteger();
        AtomicInteger clientesCompletos = new AtomicInteger();
        String prefixo = "[#" + grupo + "] @";

        threads.clear();
        for (int i = 0; i < clientes; i++) {
            final int id = i;
            // Cada cliente tem uma thread que lê e outra que envia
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
                    // este cliente não recebeu tudo
                }
                try {
                    envio.join();
                } catch (InterruptedException ignored) {
                }
            }));
        }
        for (Thread t : threads) t.join();
        long fim = System.currentTimeMillis();

        // Resultado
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

    // Lê mensagens até chegar uma que tenha o texto
    private static void esperar(DataInputStream in, String texto) throws IOException {
        while (!in.readUTF().contains(texto)) {
        }
    }
}
