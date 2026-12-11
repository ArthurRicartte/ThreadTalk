# 💬 ThreadTalk

Sistema concorrente e distribuído de troca de mensagens em tempo real desenvolvido em Java, com suporte a mensagens privadas (DM), salas de grupo fechadas, envio fragmentado de arquivos multimídia (imagens, áudios e vídeos) e dois clientes compatíveis entre si (**Interface Web** e **Swing + Terminal**).

**Disciplina:** Programação Concorrente e Distribuída (PCD) — UFPB

---

## 👥 Equipe
* **Arthur Ricartte** 
* **Marquison Sousa**
* **João Veloso**
* **Pedro Benício**

## 📁 Estrutura do Projeto

```text
ThreadTalk/
├── src/
│   ├── amostras/
│   │   ├── audios/                 # Arquivos de áudio (.wav) prontos para testes de envio
│   │   ├── images/                 # Arquivos de imagem (.jpg, .webp) prontos para testes de envio
│   │   └── videos/                 # Arquivos de vídeo (.mp4) prontos para testes de envio
│   │
│   ├── cliente/
│   │   ├── web/
│   │   │   └── index.html          # Interface web responsiva com suporte a salas, DMs e players de mídia
│   │   ├── ClienteWeb.java         # Ponte HTTP local (porta 8080) que conecta abas do navegador ao Servidor TCP
│   │   ├── EnviadorArquivo.java    # Valida formato/tamanho, fragmenta em Base64 e controla envios (Semaphore)
│   │   ├── ProtocolClient.java     # Ponto de entrada do cliente desktop (abre a GUI e inicia o loop CLI)
│   │   ├── RecebedorArquivo.java   # Remonta fragmentos recebidos e salva em ~/Downloads/ThreadTalk
│   │   ├── ServerListener.java     # Virtual Thread dedicada à escuta assíncrona do servidor no terminal
│   │   └── TelaInicial.java        # Tela de login em Java Swing com paleta de alto contraste
│   │
│   ├── servidor/
│   │   ├── ClientHandler.java      # Gerencia o handshake, autenticação de nickname e roteamento por cliente
│   │   ├── ComandosArquivo.java    # Roteador de cabeçalhos e fragmentos Base64 de mídia (/arq e /parte)
│   │   ├── ComandosGrupo.java      # Parser dos comandos de grupo (#grupo, /criar, /convidar, etc.)
│   │   ├── FilaSaida.java          # Fila produtor-consumidor thread-safe (ReentrantLock) por cliente
│   │   ├── GerenciadorGrupos.java  # Controle sincronizado de criação, convites, permissões e broadcast
│   │   ├── Grupo.java              # Modelo de dados de uma sala (líder, administradores e membros)
│   │   └── Servidor.java           # Ponto de entrada do servidor TCP (porta 4444) com Virtual Threads
│   │
│   └── teste/
│       └── TesteCarga.java         # Teste de estresse com múltiplas conexões simultâneas no servidor
│
├── LICENSE
└── README.md
```
## 📂 Descrição das Pastas

* **`src/servidor/`**: Contém toda a lógica do servidor central TCP. Utiliza *Virtual Threads* (Java 21+) para atender cada cliente de forma concorrente, `ConcurrentHashMap` para registro atômico de nicknames (`putIfAbsent`), filas individuais de saída (`FilaSaida`) para evitar mistura de bytes no socket e bloqueios sincronizados (`synchronized`) no gerenciamento de grupos.
* **`src/cliente/`**: Contém as duas implementações de cliente que compartilham o mesmo protocolo TCP:
  * **Cliente Desktop (`ProtocolClient` + `TelaInicial`):** Tela de conexão em Java Swing seguida de sessão interativa no terminal.
  * **Cliente Web (`ClienteWeb` + `web/index.html`):** Servidor HTTP local em `localhost:8080` que abre um socket TCP por aba do navegador e renderiza imagens, áudios e vídeos diretamente na conversa.
  * **Transferência de Mídia (`EnviadorArquivo` e `RecebedorArquivo`):** Quebra arquivos de até **50 MB** (PNG, JPEG, WebP, MP3, WAV e MP4) em blocos de 30 KB codificados em Base64, limitando envios simultâneos com `Semaphore`.
* **`src/amostras/`**: Diretório com arquivos multimídia leves organizados em `audios/`, `images/` e `videos/` para facilitar testes rápidos de transferência via interface web ou comando `/enviararq`.
* **`src/teste/`**: Contém a suíte `TesteCarga.java`, utilizada para validar a estabilidade e o *backlog* (`1024`) do `ServerSocket` sob centenas de conexões paralelas.

---

## 🚀 Passo a Passo para Executar

### Pré-requisitos
* **Java JDK 21 ou superior** (necessário devido ao uso de *Virtual Threads*).
* **Git** instalado na máquina.

### 1. Clonar o repositório
Abra o terminal e execute:

```bash
git clone https://github.com/ArthurRicartte/ThreadTalk.git
cd ThreadTalk
```

### 2. Compilar o projeto
Na pasta raiz (`ThreadTalk`), compile todas as classes para o diretório `out`:

```bash
javac -d out src/servidor/*.java src/cliente/*.java src/teste/*.java
```

### 3. Iniciar o Servidor (obrigatório)
Em um terminal, suba o servidor principal na porta `4444`:

```bash
java -cp out servidor.Servidor
```
> O terminal exibirá `0.0.0.0:4444` indicando que está pronto para receber conexões. Mantenha esse terminal aberto.

---

### 4. Conectar Clientes

Você pode usar apenas a **Interface Web**, apenas o **Cliente Desktop (Swing/CLI)** ou **ambos ao mesmo tempo** — eles se comunicam normalmente.

#### Opção A: Pela Interface Web (Recomendado para mídia e grupos)
1. Em um **segundo terminal**, inicie a ponte HTTP do cliente web:
   ```bash
   java -cp out cliente.ClienteWeb
   ```
2. Abra o navegador e acesse **`http://localhost:8080`**.
3. Informe o **IP** (`localhost`), a **Porta** (`4444`) e um **Nickname** único.
4. Para simular múltiplos usuários, abra novas abas em `http://localhost:8080` com outros nicknames.
5. Para enviar imagens, áudios ou vídeos, selecione uma conversa (`@usuario` ou `#grupo`) na barra lateral esquerda e clique no botão de anexo na barra inferior.

#### Opção B: Pelo Cliente Desktop (Swing + Terminal)
1. Em outro terminal, execute:
   ```bash
   java -cp out cliente.ProtocolClient
   ```
2. Preencha **IP** (`localhost`), **Porta** (`4444`) e **Nickname** na janela Swing e clique em **Conectar ao ThreadTalk**.
3. Após conectar, utilize o terminal para digitar mensagens e comandos. *(Para abrir vários clientes pela IDE, habilite a opção **Allow multiple instances** nas configurações de execução).*

---

## 💻 Comandos Disponíveis

| Comando | Descrição |
| :--- | :--- |
| `/help` | Exibe a lista de todos os comandos disponíveis |
| `/list` | Lista os usuários conectados no momento |
| `@usuario <mensagem>` | Envia uma mensagem privada (DM) para o usuário informado |
| `/criar <grupo>` | Cria um novo grupo fechado (você se torna o líder) |
| `/convidar <#grupo> <@usuario>` | Convida um usuário para o grupo (apenas líder/administradores) |
| `/aceitar <#grupo>` | Aceita o convite recebido para entrar em um grupo |
| `/recusar <#grupo>` | Recusa o convite recebido para um grupo |
| `/remover <#grupo> <@usuario>` | Remove um membro do grupo (apenas líder/administradores) |
| `/admin <#grupo> <@usuario>` | Promove um membro a administrador do grupo (apenas o líder) |
| `/sairgrupo <#grupo>` | Sai de um grupo (atalho: `/sair`) |
| `/membros <#grupo>` | Lista os participantes do grupo |
| `/grupos` | Lista os grupos existentes |
| `#grupo <mensagem>` | Envia uma mensagem para todos os membros do grupo |
| `/enviararq <#grupo\|@usuario> <caminho>` | Envia imagem (`PNG/JPEG/WebP`), áudio (`MP3/WAV`) ou vídeo (`MP4`) de até 50 MB |
| `/q` | Encerra a conexão e sai do chat |

### Exemplos de envio de mídia pelo terminal
```text
/enviararq @arthur src/amostras/images/spike.jpg
/enviararq #pcd src/amostras/audios/melodia.wav
/enviararq @arthur src/amostras/videos/video_teste.mp4
```
> Todos os arquivos recebidos são salvos automaticamente na pasta **`Downloads/ThreadTalk`** do usuário.

---

## 🌐 Executando em Rede Local (PCs Diferentes)

1. No computador que executará o `servidor.Servidor`, descubra o IP local (`ipconfig` no Windows ou `ip a` no Linux) e libere a porta TCP **`4444`** no firewall.
2. Nos demais computadores, execute apenas o cliente (`ClienteWeb` ou `ProtocolClient`) e informe o **IPv4 da máquina servidora** no campo de IP da tela inicial.
