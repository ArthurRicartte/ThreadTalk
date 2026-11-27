package cliente;

//Importações para a interface
import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import java.awt.*;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;

// JFrame é a janela principal da tela de login/conexão
public class TelaInicial extends JFrame {
    // Caixas de texto onde o usuário digita os dados
    private final JTextField txtIp = new JTextField("localhost");
    private final JTextField txtPorta = new JTextField("4444");
    private final JTextField txtNickname = new JTextField();

    // Texto de aviso (ex: "Conectando..." ou mensagens de erro) e botão principal
    private final JLabel lblStatus = new JLabel(" ");
    private final JButton btnConectar = new JButton("Conectar ao ThreadTalk");

    // Paleta de cores de alto contraste para facilitar a leitura
    private static final Color COR_FUNDO = new Color(248, 250, 252);
    private static final Color COR_CAMPO_BG = Color.WHITE;
    private static final Color COR_TEXTO = new Color(15, 23, 42);
    private static final Color COR_ROTULO = new Color(30, 41, 59);
    private static final Color COR_BORDA = new Color(100, 116, 139);
    private static final Color COR_DESTAQUE = new Color(29, 78, 216);
    private static final Color COR_ERRO = new Color(185, 28, 28);
    private static final Color COR_INFO = new Color(30, 64, 175);

    // Construtor: monta todo o visual da janela antes de ela aparecer
    public TelaInicial() {
        setTitle("ThreadTalk - Conexão");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE); // Fecha o programa ao clicar no 'X'
        setResizable(true);                            // Permite redimensionar ou maximizar a janela

        // Painel principal que organiza os elementos um embaixo do outro (eixo Y)
        JPanel panel = new JPanel();
        panel.setBackground(COR_FUNDO);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(28, 32, 28, 32)); // Espaçamento interno (margem)
        panel.setPreferredSize(new Dimension(460, 410));

        // Título grande no topo
        JLabel titulo = new JLabel("ThreadTalk");
        titulo.setForeground(COR_TEXTO);
        titulo.setFont(new Font("SansSerif", Font.BOLD, 26));
        titulo.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Subtítulo explicativo
        JLabel subtitulo = new JLabel("Preencha os dados para entrar no chat");
        subtitulo.setForeground(COR_ROTULO);
        subtitulo.setFont(new Font("SansSerif", Font.PLAIN, 14));
        subtitulo.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Adiciona os textos e os 3 campos com espaçamentos verticais entre eles
        panel.add(titulo);
        panel.add(Box.createVerticalStrut(4));
        panel.add(subtitulo);
        panel.add(Box.createVerticalStrut(20));
        panel.add(criarCampo("IP do Servidor:", txtIp));
        panel.add(Box.createVerticalStrut(14));
        panel.add(criarCampo("Porta:", txtPorta));
        panel.add(Box.createVerticalStrut(14));
        panel.add(criarCampo("Nickname:", txtNickname));
        panel.add(Box.createVerticalStrut(14));

        // Área reservada para mensagens de erro ou status
        lblStatus.setForeground(COR_ERRO);
        lblStatus.setFont(new Font("SansSerif", Font.BOLD, 14));
        lblStatus.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(lblStatus);
        panel.add(Box.createVerticalStrut(14));

        // Estilização do botão de conectar
        btnConectar.setBackground(COR_DESTAQUE);
        btnConectar.setForeground(Color.WHITE);
        btnConectar.setFocusPainted(true);
        btnConectar.setOpaque(true);
        btnConectar.setBorderPainted(false);
        btnConectar.setFont(new Font("SansSerif", Font.BOLD, 15));
        btnConectar.setCursor(new Cursor(Cursor.HAND_CURSOR)); // Muda o mouse para "mãozinha"
        btnConectar.setPreferredSize(new Dimension(396, 46));
        btnConectar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
        btnConectar.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(btnConectar);

        // Faz o botão funcionar tanto clicando nele quanto apertando 'Enter' no teclado
        btnConectar.addActionListener(e -> tentarConectar());
        getRootPane().setDefaultButton(btnConectar);

        add(panel);
        pack();                        // Ajusta o tamanho da janela automaticamente ao conteúdo
        setMinimumSize(getSize());     // Impede que a janela fique menor que o necessário
        setLocationRelativeTo(null);   // Centraliza a janela no meio da tela
    }

    // Método auxiliar para não repetir código na criação dos 3 campos (Rótulo + Caixa)
    private JPanel criarCampo(String rotulo, JTextField campo) {
        JPanel box = new JPanel(new BorderLayout(0, 6));
        box.setOpaque(false);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        box.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel lbl = new JLabel(rotulo);
        lbl.setForeground(COR_ROTULO);
        lbl.setFont(new Font("SansSerif", Font.BOLD, 14));

        campo.setBackground(COR_CAMPO_BG);
        campo.setForeground(COR_TEXTO);
        campo.setCaretColor(COR_TEXTO); // Cor do cursor piscando dentro da caixa
        campo.setFont(new Font("SansSerif", Font.PLAIN, 15));
        // Junta a linha da borda externa com um espaçamento interno para o texto não encostar na borda
        campo.setBorder(new CompoundBorder(
                new LineBorder(COR_BORDA, 1, true),
                new EmptyBorder(8, 10, 8, 10)
        ));

        box.add(lbl, BorderLayout.NORTH);
        box.add(campo, BorderLayout.CENTER);
        return box;
    }

    // Executa quando o usuário clica em "Conectar"
    private void tentarConectar() {
        String ip = txtIp.getText().trim();
        String portaTexto = txtPorta.getText().trim();
        String nick = txtNickname.getText().trim();

        // Verifica se algum campo ficou vazio
        if (ip.isEmpty() || portaTexto.isEmpty() || nick.isEmpty()) {
            lblStatus.setForeground(COR_ERRO);
            lblStatus.setText("Preencha todos os campos.");
            return;
        }

        // Garante que a porta digitada seja um número válido
        int porta;
        try {
            porta = Integer.parseInt(portaTexto);
        } catch (NumberFormatException ex) {
            lblStatus.setForeground(COR_ERRO);
            lblStatus.setText("Porta inválida.");
            return;
        }

        // Trava o botão para evitar cliques duplos enquanto tenta conectar
        btnConectar.setEnabled(false);
        lblStatus.setForeground(COR_INFO);
        lblStatus.setText("Conectando ao servidor...");

        // Abre uma thread separada para a rede não travar a janela visual
        Thread.startVirtualThread(() -> {
            try {
                // Conecta no servidor e abre os canais de leitura e escrita
                Socket socket = new Socket(ip, porta);
                DataInputStream in = new DataInputStream(socket.getInputStream());
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());

                // Lê o pedido de nickname do servidor e envia o nome escolhido
                String promptServidor = in.readUTF();
                if (promptServidor.startsWith("NICK_REQ")) {
                    out.writeUTF(nick);
                    out.flush();
                }

                // Lê a resposta do servidor para saber se o nickname foi aceito
                String resposta = in.readUTF();
                if (resposta.contains("Bem-vindo")) {
                    // Volta para a thread visual para fechar esta janela e iniciar o chat no console
                    SwingUtilities.invokeLater(() -> {
                        dispose();
                        ProtocolClient.iniciarSessaoCLI(socket, in, out, nick, resposta);
                    });
                } else {
                    // Se o nickname já estiver em uso ou inválido, fecha o socket e mostra o aviso
                    socket.close();
                    SwingUtilities.invokeLater(() -> {
                        lblStatus.setForeground(COR_ERRO);
                        lblStatus.setText(resposta.replace("[Servidor] ", ""));
                        btnConectar.setEnabled(true);
                    });
                }
            } catch (IOException ex) {
                // Caso o servidor esteja desligado ou o IP/porta não responda
                SwingUtilities.invokeLater(() -> {
                    lblStatus.setForeground(COR_ERRO);
                    lblStatus.setText("Falha ao conectar em " + ip + ":" + porta);
                    btnConectar.setEnabled(true);
                });
            }
        });
    }

    // Ponto de entrada caso você rode a TelaInicial diretamente
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new TelaInicial().setVisible(true));
    }
}