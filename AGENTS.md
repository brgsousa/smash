# S.M.A.S.H. — contexto para o agente de código (Codex etc.)

Jogo Android de combate de robôs em arena, visão de cima estilo GTA 2,
multiplayer na LAN (Wi-Fi local), até 4 jogadores. Java puro, sem AndroidX,
sem bibliotecas externas. Pacote `com.bruno.smash`, minSdk 24, targetSdk 34,
landscape tela cheia. Versão atual: **1.6** (versionCode 7).

## Estrutura
- `app/src/main/java/com/bruno/smash/Game.java` — lógica/simulação do jogo
  (host autoritativo, regras de round/partida, robôs, poderes, IA).
- `.../MainActivity.java` — UI, renderização em Canvas, telas (menu, lobby,
  preparação, arena, campeão, pontuação), toque/joystick.
- `.../Net.java` — rede LAN: descoberta UDP broadcast (porta 47777), estado
  a 25 Hz (UDP 47778), handshake de versão, sincronização de pontuação.
- `.../Score.java` — tabela de pontuação do multiplayer (só partidas contra
  pessoas; nunca treino/bots), UUID de instalação, merge entre celulares.
- `.../Nickname.java` — escolha/edição de nickname, sugestão pelo nome do aparelho.
- `.../Audio.java` — música e efeitos (arquivos em `res/raw`).
- `app/src/main/res/` — sprites (drawable-nodpi), sons (raw), strings/temas.
- `tools/` — scripts Python que geraram sprites e áudio.
- `README.md` — histórico completo de versões e decisões; leia antes de mudar regras.

## Regras que não podem quebrar
- **Textos de interface em português sempre com acentuação correta.**
- Partida melhor de 3: mínimo 3 rounds; depois, líder único com 2+ vitórias
  é campeão; empate gera rounds extras. Round = último sobrevivente.
- Multiplayer exige **mesma versão** em todos os celulares (handshake recusa
  versão diferente). Ao lançar versão nova, suba `versionCode`/`versionName`
  em `app/build.gradle` E nos scripts `build.ps1`/`build-manual.sh`.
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
- VS Code: `Ctrl+Shift+B` roda o build manual (`build.ps1` no Windows,
  `build-manual.sh` no Linux/macOS) e gera `smash.apk` assinado com a chave
  debug. Requer JDK 17+ e Android SDK (build-tools 34.0.0, platform android-34).
- Alternativa: projeto Gradle padrão (`app/build.gradle`, AGP 8.5.2) —
  abre no Android Studio e na extensão Gradle do VS Code.
- Instalar por cima da versão anterior mantém nickname e pontuação.
  Reinstalar do zero gera novo UUID e perde o vínculo com os pontos antigos.
