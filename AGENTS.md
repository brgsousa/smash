# S.M.A.S.H. — contexto para o agente de código (Codex etc.)

Jogo para Android e Windows x64 de combate de robôs em arena, visão de cima estilo GTA 2,
multiplayer na LAN (Wi-Fi local), até 4 jogadores. Java puro, sem AndroidX,
sem bibliotecas externas. Pacote `com.bruno.smash`, minSdk 24, targetSdk 34,
landscape tela cheia. Versão atual: **3.9** (versionCode 30).

## Estrutura
- Android e PC compilam os mesmos Game, Net, NetworkDiagnostic, Score, Nickname e MainActivity.
  Mantenha regras, telas e protocolo compartilhados. Apenas Platform e Audio
  têm implementações por plataforma. O adaptador Java2D fica em `desktop/`.
- `app/src/main/java/com/bruno/smash/Game.java` — lógica/simulação do jogo
  (host autoritativo, regras de round/partida, robôs, poderes, IA).
- `.../ArenaGL.java` — renderizador Android OpenGL ES 2 com snapshots de ArenaScene e malhas de ArenaModels.
- `.../MainActivity.java` — UI, renderização em Canvas, telas (menu, lobby,
  preparação, arena, campeão, pontuação), toque/joystick.
- `.../Net.java` — rede LAN: descoberta UDP broadcast (porta 47777), estado
  a 30 Hz (UDP 47778), handshake de versão, ping/RTT, fila de comandos e mailbox de snapshots e sincronização de pontuação.
- `.../NetworkDiagnostic.java` — teste UDP separado da partida, servidor/cliente na porta 47779, RTT/loss/jitter.
- `.../Score.java` — tabela de pontuação do multiplayer (só partidas com pelo menos dois humanos; nunca treino/bot campeão), UUID de instalação, merge entre celulares.
- `.../Nickname.java` — escolha/edição de nickname, sugestão pelo nome do aparelho.
- `.../Audio.java` — música e efeitos (arquivos em `res/raw`).
- `app/src/main/res/` — sprites (drawable-nodpi), sons (raw), strings/temas.
- `tools/` — scripts Python que geraram sprites e áudio.
- `README.md` — histórico completo de versões e decisões; leia antes de mudar regras.

## Regras que não podem quebrar
- **Textos de interface em português sempre com acentuação correta.**
- Na melhor de 3, o líder isolado com 2+ vitórias é campeão. Se o mesmo
  jogador vencer os dois primeiros rounds, a partida termina por 2 a 0.
  Na melhor de 5, requer líder isolado com 3+ vitórias. Sem campeão, jogue outro round. O último sobrevivente vence o round.
- Multiplayer exige dois humanos conectados inclusive com preenchimento por IA. Bots têm o dobro de HP. Power-ups: raio global (12 de dano base aos demais), lentidão global (50% por 4 s aos demais), cura e escudo; percepção individual de 0–2 s por bot e item.
- Multiplayer exige **mesma versão** em todos os celulares (handshake recusa
  versão diferente). Ao lançar versão nova, suba `versionCode`/`versionName`
  em `app/build.gradle` e `Game.java`. O script deriva os metadados.
- Pontuação: +1 por partida vencida contra pessoas, nunca por round/bot;
  anti-duplicação por ID de partida; tabela sincroniza celular a celular.
- Preparação de 15 s ao iniciar (v1.6): escolher robô + ACEITAR E ENTRAR;
  todos aceitando começa na hora; tempo esgotado força entrada com o robô
  selecionado; host pode cancelar. Treino contra IA começa instantâneo.
- Cliente segue a fase transmitida pelo host (não depende de pacote único);
  host aguarda confirmação de entrada dos clientes. Não regredir isso (bug da v1.4).
- Toda a lógica/desenho/rede compartilha uma trava única (`stateLock`) —
  foi a correção do crash da v1.0. Não acessar listas do jogo fora da trava.
- Robô morto vira destroço no chão, desenhado abaixo dos vivos, some em ~4 s.

## Build
- No Linux, `./build-windows.sh` gera o ZIP portátil para Windows com JRE.
  A opção `--jar` permite testar o desktop só com JDK 17+. Veja README.md.
- VS Code: `Ctrl+Shift+B` executa `bash ./build-manual.sh` no Linux e gera
  `smash-v3.9.apk` assinado com a chave oficial do Smash. Requer JDK 17+, `zip`
  e Android SDK (Build Tools 34.0.0 e plataforma Android 34).
- Para releases Android, use **GitHub Actions: Android - APK assinado**, disparo
  manual na main; `publish_release=true` somente para versão inédita. Não acione
  automaticamente em pushes, para poupar minutos. Os Secrets da chave oficial
  já são configurados no repositório; nunca mostre ou versione a chave/senha.
- O build manual também usa a mesma keystore e valida a impressão digital
  pública. Não gere substituta, não remova o verificador e não publique APK
  de depuração. Antes de publicar, o certificado precisa coincidir com v2.0.
- Alternativa: projeto Gradle padrão (`app/build.gradle`, AGP 8.5.2) —
  abre no Android Studio e na extensão Gradle do VS Code.
- Instalar por cima da versão anterior mantém nickname e pontuação.
  Reinstalar do zero gera novo UUID e perde o vínculo com os pontos antigos.
