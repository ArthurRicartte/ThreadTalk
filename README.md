# ThreadTalk
Sistema concorrente e distribuído para troca de mensagens entre usuários.
# 💬 ThreadTalk — Trilha de Desenvolvimento e Acompanhamento

**Disciplina:** Programação Concorrente e Distribuída (PCD) — UFPB  
**Previsão de Entrega:** Primeira ou segunda semana de dezembro de 2026  

> **📌 Orientações de Uso:**
> - **Responsável:** Insira o `@usuario` ou nome do integrante encarregado da tarefa.
> - **Status:** Atualize entre `🔴 A Fazer`, `🟡 Em Progresso` ou `🟢 Concluído`.
> - **Commits/Notas:** Adicione o hash do commit, link da PR ou observações técnicas.
> - **Estratégia:** O desenvolvimento inicial e os testes ocorrem via terminal (CLI), evoluindo incrementalmente para a interface gráfica.

---

## 🚀 Fase 1: Servidor Base e Chat 1-para-1 (Texto)
**Objetivo:** Estabelecer a infraestrutura de rede básica, conexão via Sockets TCP e protocolo de mensagens de texto simples entre 2 clientes via servidor.

| Estágio | Tarefa / Descrição | Responsável | Status | Commits / Notas |
| :--- | :--- | :---: | :---: | :--- |
| **1.1** | **Infraestrutura do Servidor:** Criar a aplicação do servidor para escutar conexões em uma porta padrão, aceitar novas conexões em loop e gerenciar cada cliente de forma independente. | `Arthur` | 🟢 Concluído | - |
| **1.2** | **Conexão do Cliente:** Criar a aplicação cliente para conectar ao servidor, configurar envio/recebimento de mensagens e tratar erros de conexão, quedas de rede e encerramento limpo. | `Arthur` | 🟢 Concluído | - |
| **1.3** | **Concorrência no Cliente:** Criar tarefa dedicada para escutar mensagens do servidor continuamente sem travar o terminal e outra para ler a digitação do usuário. *(Entregável: CLI funcional e responsiva).* | `Arthur` | 🟢 Concluído | - |
| **1.4** | **Mensagens Privadas & Tela Inicial:** Mapear clientes conectados por nickname no servidor, definir protocolo de DM (`@usuario mensagem`) e criar tela inicial da GUI (IP, porta e nickname). | `Arthur` | 🟢 Concluído | - |

---

## 👥 Fase 2: Conversa em Grupos (Salas) & Concorrência Avançada
**Objetivo:** Suportar múltiplas salas e gerenciar acessos simultâneos com foco em escalabilidade e segurança de threads.

| Estágio | Tarefa / Descrição | Responsável | Status | Commits / Notas |
| :--- | :--- | :---: | :---: | :--- |
| **2.1** | **Gerenciador de Grupos e Salas:** Criar estrutura no servidor para armazenar/organizar salas, implementar comandos de criar, entrar e sair, e fazer broadcast para os membros da sala. | `JVsegundo` / `Marquison` | 🟢 Concluído | `ddfbe5d`, `a61880e`. Classes `Grupo`, `GerenciadorGrupos` e `ComandosGrupo`. Grupos fechados: quem cria é o líder; líder e administradores convidam (`/convidar`) e removem (`/remover`); o convite chega na DM e a pessoa responde com `/aceitar` ou `/recusar`; o líder escolhe administradores (`/admin`). Também `/sairgrupo`, `/membros`, `/grupos`, `#grupo msg` e `/help`. |
| **2.2** | **Controle de Acesso Simultâneo:** Proteger dados compartilhados no servidor contra condições de corrida (entrada, saída e envio simultâneo) e validar nicknames duplicados. | `JVsegundo` / `Marquison` | 🟢 Concluído | `6482cf1` + fila de saída. Nick único com `putIfAbsent` atômico. Mudanças nos grupos protegidas por `synchronized(LOCK)`, sem I/O dentro. Cada cliente tem uma `FilaSaida` (produtor-consumidor com buffer limitado, `ReentrantLock` + `Condition`) e uma única thread que escreve no socket, então as mensagens não se misturam. Um cliente que para de ler é desconectado em vez de travar quem manda mensagem para ele. |
| **2.3** | **Escalabilidade do Servidor:** Otimizar o gerenciamento de threads/tarefas (ex: Virtual Threads) para suportar múltiplos clientes em paralelo com menor consumo de memória e realizar testes de carga. | `Arthur` / `Marquison` | 🟢 Concluído | Virtual Threads por cliente (uma lê e uma escreve). `teste.TesteCarga` mostrou clientes travando com 200+ conexões simultâneas: o backlog do `ServerSocket` passou de 50 para 1024. Resultado: 1000 clientes simultâneos, 5 milhões de entregas sem perda, com ~50 threads do sistema. |
| **2.4** | **Interface Gráfica para Grupos:** Atualizar a GUI com painel lateral de usuários online, navegação entre salas ativas e exibição organizada do histórico de cada sala. | `Marquison` | 🟢 Concluído | `b6c74ae`. Interface web: `cliente.ClienteWeb` (ponte HTTP ↔ Socket, uma Virtual Thread por requisição) + `src/cliente/web/index.html` (Tailwind). Painel com grupos, mensagens diretas e usuários online; histórico separado por conversa. |

---

## 🖼️ Fase 3: Envio e Recepção de Imagens
**Objetivo:** Permitir o envio de arquivos de imagem (`PNG`/`JPEG`/`WebP`) sem interromper a troca de mensagens de texto.

| Estágio | Tarefa / Descrição | Responsável | Status | Commits / Notas |
| :--- | :--- | :---: | :---: | :--- |
| **3.1** | **Formato de Envio de Arquivos:** Definir cabeçalho/pacote identificando o tipo de payload (texto ou imagem), tamanho em bytes e rotina de leitura/escrita binária. | `Marquison` | 🟢 Concluído | A imagem vai em partes de 30 KB, cada uma como texto em Base64 (cabe no limite de 64 KB do `writeUTF`): `/arq <destino> <id> <partes> <nome>` e `/parte <destino> <id> <n> <base64>`. O formato é conferido pelos primeiros bytes: PNG, JPEG ou WebP (e, na Fase 4, áudio e vídeo). |
| **3.2** | **Envio em Segundo Plano:** Criar tarefa dedicada no cliente para upload de imagens em background sem travar o envio ou recebimento de texto. | `Marquison` | 🟢 Concluído | `EnviadorArquivo`: o envio roda numa Virtual Thread e um `Semaphore(2)` limita os envios simultâneos. Cada parte é escrita sozinha (`synchronized(out)`), então o texto passa entre as partes. |
| **3.3** | **Recepção e Download pelo Servidor:** Ajustar o servidor para receber e retransmitir imagens ao grupo, salvando automaticamente o arquivo na pasta de downloads do receptor. | `Marquison` | 🟢 Concluído | `ComandosArquivo` no servidor só repassa cada parte pelas filas dos destinatários (grupo ou DM). `RecebedorArquivo` no cliente junta as partes em ordem e salva em `~/Downloads/ThreadTalk`. |
| **3.4** | **Exibição de Imagens na Interface:** Exibir a imagem ou miniatura clicável no chat e adicionar o botão *"Anexar Imagem"* com seletor de arquivos na GUI. | `Marquison` | 🟢 Concluído | Web: botão "Arquivo" e miniatura clicável na conversa. Terminal: `/enviararq <#grupo\|@usuario> <arquivo>` (ou `/enviarimg`) e aviso com o caminho do arquivo salvo. |

---

## 🎬 Fase 4 (Desafio): Envio de Vídeo e Streaming de Áudio (MP3/WAV)
**Objetivo:** Implementar o envio fragmentado de arquivos de mídia grandes e a reprodução de áudio no cliente.

| Estágio | Tarefa / Descrição | Responsável | Status | Commits / Notas |
| :--- | :--- | :---: | :---: | :--- |
| **4.1** | **Divisão de Arquivos Grandes:** Fragmentar arquivos de áudio e vídeo em *chunks* (pequenos blocos) para envio contínuo com controle de fluxo. | `Marquison` | 🟢 Concluído | Mesmo envio em partes da Fase 3 (`EnviadorArquivo`), agora para MP3, WAV e MP4, até 50 MB. Controle de fluxo: se a `FilaSaida` de quem recebe enche, quem envia espera (produtor-consumidor). Teste: áudio de 40 MB num grupo com mensagens de texto passando no meio, arquivo idêntico ao original. |
| **4.2** | **Transmissão e Organização no Servidor:** Retransmitir os blocos de áudio e vídeo mantendo a ordenação correta dos pacotes para os ouvintes da sala. | `Marquison` | 🟢 Concluído | `ComandosArquivo` repassa as partes na ordem em que chegam; cada cliente tem uma fila e uma única thread escrevendo, então a ordem se mantém. O `RecebedorArquivo` confere o número de cada parte e descarta o arquivo se alguma vier fora de ordem. |
| **4.3** | **Reprodução de Áudio no Cliente:** Integrar player de áudio no cliente para reproduzir as mensagens de voz/áudio diretamente na aplicação. | `Marquison` | 🟢 Concluído | Como no WhatsApp: o arquivo chega inteiro e aparece na conversa com o player de áudio ou vídeo do navegador. O `ClienteWeb` atende pedidos de pedaços do arquivo (cabeçalho `Range`), então dá para pular para qualquer ponto. Terminal: salva em `~/Downloads/ThreadTalk` e mostra o caminho. |
| **4.4** | **Recursos de Mídia e Polimento Final:** Adicionar botões de gravação/envio de áudio, player com barra de progresso, polimento visual final e testes de entrega. | `Marquison` | 🟡 Em Progresso | Feito: botão "Arquivo" para enviar, player com barra de progresso, o áudio não para quando chega outra mensagem, testes de entrega. Exemplos para testar em `src/amostras/` (imagens, áudios WAV e um vídeo MP4). Gravação de áudio pelo microfone ficou para depois. |
