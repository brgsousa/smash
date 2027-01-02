# S.M.A.S.H. — Briga de Robôs na Arena

Combate de robôs com visão de cima para Android 7.0 ou superior e Windows 10/11 x64.
Treine contra a IA ou jogue com 2 a 4 pessoas na mesma rede local. Todos os dispositivos
precisam usar a **mesma versão** do jogo.

**Versão 3.9** · `versionCode 30` · `com.bruno.smash` · minSdk 24 · targetSdk 34

## Baixar para Android

Baixe o APK assinado na [página da versão mais recente](https://github.com/brgsousa/smash/releases/latest), sem precisar baixar o código.

## Jogar no Windows

Baixe o ZIP para Windows x64 na [página da versão mais recente](https://github.com/brgsousa/smash/releases/latest)
quando disponível ou compile o pacote conforme o guia abaixo. Extraia todo o
conteúdo de **smash-v3.9-windows-x64.zip** e abra **SMASH/SMASH.exe**.
Mantenha `smash.jar` e `runtime` junto ao executável. O jogo inclui o Java,
abre em janela redimensionável e aceita um jogador por computador.

| Ação | Teclado | Mouse |
|---|---|---|
| Mover | W, A, S, D | |
| Poder 1 | J | Botão esquerdo |
| Poder 2 | K | Botão direito |
| Superpoder | L | Botão dourado na tela |
| COMBO (quando ativado) | U | Botão roxo na tela |
| Voltar ao menu | Esc | Sair |
| Fechar pelo menu | Esc | SAIR DO JOGO / Fechar janela |

O PC pode criar ou procurar partidas com Android na mesma LAN. O jogo usa UDP
47777 e 47778. A descoberta depende de broadcast na rede local. Cada perfil
do Windows guarda seu identificador, nome e pontuação em `%USERPROFILE%\.smash`.
PC e celular têm identidades distintas na mesma classificação.

## Como jogar

1. **Menu**: na primeira abertura o jogo pede seu nickname (já sugerindo o nome
   do dono do aparelho quando encontra); depois, edite tocando em
   "Nickname: X ✎ EDITAR". Escolha CRIAR PARTIDA (host), PROCURAR PARTIDAS
   NA REDE (cliente) ou TREINO CONTRA ROBÔS IA (solo, para testar sozinho).
2. **LAN**: todos na mesma rede Wi-Fi e com a **mesma versão** do jogo. O cliente toca em
   PROCURAR e a lista mostra as salas encontradas (nome do host, jogadores, versão).
   Versão diferente é recusada com mensagem nos dois lados. Máximo de 4 jogadores.
3. **Lobby** — Cada jogador escolhe um robô e os convidados tocam em PRONTO.
   O host pode desligar **obstáculos** e **power-ups** (ambos ligados por padrão), preencher vagas com bots (mínimo de dois humanos conectados) e ativar o **COMBO** (desligado por padrão).
   Escolha **melhor de 3** ou **melhor de 5** no cartão PARTIDA. O botão INICIAR confirma o host. Se todos já estiverem prontos, a contagem começa
   imediatamente com o aviso **TODOS PRONTOS!**. Caso contrário, há até 15 s
   para aceitar. Trocar de robô durante a preparação exige novo aceite.
   O host pode cancelar a preparação. Ao fim do prazo, todos entram com o robô escolhido.
   No **treino**, escolha de 1 a 3 bots, ligue ou desligue obstáculos, power-ups e COMBO e selecione
   FÁCIL, MÉDIO (IA da v1.8, padrão) ou DIFÍCIL e o formato melhor de 3/5. As opções ficam mantidas nas revanches.
   No menu principal, **SAIR DO JOGO** encerra o aplicativo no Android e Windows.
4. **Partida** — Na melhor de 3, quem vence os dois primeiros rounds é campeão
   por **2 a 0**. Se ficar 1 a 1, a partida segue para o terceiro round.
   Se ainda não houver um líder isolado com pelo menos duas vitórias, há rounds
   extras. Na melhor de 5, são necessárias três vitórias; em caso de empate,
   também há rounds extras. O último sobrevivente vence o round. Se todos explodirem juntos,
   o round termina empatado e ninguém pontua.
5. **Controles**: joystick virtual à esquerda (arraste para dirigir); três botões de
   poder à direita, com recarga (cooldown) visível. Se o COMBO estiver ativado, aparece um quarto botão, roxo, que aciona os três poderes com sua própria recarga de 26 s; no PC, use U. Em telas grandes, o joystick e os botões ficam proporcionalmente menores. Durante a contagem, o direcional já pode ser mantido na direção desejada. Os robôs ficam imóveis e os poderes bloqueados até o início da luta. Bater nos outros tira vida conforme
   a velocidade/massa — explodiu, está fora do round.

Cada partida iniciada com pelo menos dois humanos conectados e vencida por um humano vale **1 ponto** na tabela de **PONTUAÇÃO**.
Vitórias em rounds e treinos contra a IA não somam pontos.

## Robôs e poderes (três individuais, com cooldown)

| Robô | Vida | Poder 1 | Poder 2 | Superpoder exclusivo |
|---|---|---|---|---|
| TRITURADOR | 125 | Serra frontal (dano contínuo à frente, 2,6 s) | Turbo (arrancada) | VÓRTICE: atrai adversários próximos e causa 12 de dano (13 s de recarga) |
| MARTELO | 150 | Martelada vertical frontal (48 de dano, exige precisão) | Onda de choque (empurra todos perto) | FORTALEZA: reduz 65% dos danos por 3,5 s (14 s) |
| LANÇADOR | 105 | Míssil teleguiado | Mina terrestre (até 3, explode ao encostar) | SALTO: teletransporte para um ponto livre à frente (11 s) |
| TESLA | 110 | Arco elétrico em cadeia (até 3 robôs) | Pulso EMP (atordoa perto + escudo) | DRENO: absorve até 16 HP de um adversário próximo (14 s) |

Os bots têm o dobro de HP do chassis em qualquer nível, inclusive no multiplayer. Cada bot demora aleatoriamente de 0 a 2 s para perceber cada power-up que surge.

Power-ups: coração (+18 HP), escudo temporário (18 HP, absorve 55% do dano), raio (12 HP de dano base em todos os outros robôs vivos; respeita escudos) e lentidão (velocidade e aceleração reduzidas em 50% durante 4 s para todos os outros robôs vivos). Os quatro tipos aparecem aleatoriamente longe dos jogadores e desaparecem em 6 s se não coletados.

No treino DIFÍCIL, os bots tomam decisões mais rápidas, atacam com mais precisão e contornam as rodas de espinhos, antecipando sua inércia.

## Latência no multiplayer (v3.6)

O HUD mostra **FPS** (taxa de desenho da interface) e **PING** em milissegundos
(ida e volta de eco rápido, independente da fila da simulação no host). **HOST
+... ms** separa a espera de aplicação dos comandos recebidos pelo anfitrião.
No host, **MAX** é o maior ping recente de um convidado humano; no treino,
LOCAL 0 ms. O convidado também vê **ESTADO** quando a última amostra está
atrasada. "--" indica ausência de medição recente.

No Android, durante uma sessão LAN em primeiro plano, ambos os participantes
solicitam o modo Wi-Fi de baixa latência (Android 10+, ou modo de alta
performance no Android 7–9). O indicador WI-FI LL confirma que o pedido de
bloqueio do rádio foi adquirido, não que o fabricante/roteador o suporta
efetivamente. O bloqueio é liberado ao minimizar, desconectar ou fechar o
jogo, evitando consumo de bateria fora da sessão. A permissão WAKE_LOCK
serve apenas ao WifiLock nesta funcionalidade. O modo não força ativar o
Wi-Fi, não altera as configurações do roteador e não elimina interferência
ou filas na rede. [Documentação Android](https://developer.android.com/reference/android/net/wifi/WifiManager#WIFI_MODE_FULL_LOW_LATENCY).

O FPS mede desenho; PING alto com HOST baixo aponta para a rede/dispositivos,
enquanto HOST alto indica comandos esperando aplicação no computador
anfitrião. Com todos na versão atual, os três números ajudam no diagnóstico.

A versão reduz o atraso de jogabilidade sem mudar a autoridade do host:
snapshots em 30 Hz com resíduo de tempo preservado, comandos alterados e
poderes transmitidos no próximo tick (até 60 Hz), heartbeat de entrada a 30 Hz,
sequências para impedir que pacotes fora de ordem restaurem movimento velho,
codificação numérica compacta, menos sincronização de ranking durante a luta,
eliminação de tarefas desnecessárias na fila da interface e leitura UDP independente do desenho, com fila de no máximo quatro snapshots recentes
no cliente. Na 3.6 o leitor do host também é separado: responde ao ping sem
competir com o desenho, agrupa as entradas recentes por cliente e aplica o
direcional mais novo, mantendo ações únicas e rejeitando rounds antigos. Os
sockets pedem classe de tráfego de baixa latência (melhor esforço, sem supor
que o sistema ou roteador honrará essa prioridade).
Velocidades autoritativas permitem prever visualmente por até 120 ms nos
outros robôs e 160 ms na figura local, que mantém sua velocidade visual entre
amostras e corrige suavemente a diferença. O deslocamento em relação ao estado
real é limitado a 65 unidades. Colisões, poderes, dano e pontuação continuam
definidos pelo host. Previsão respeita contagem, atordoamento, paredes e
obstáculos e se corrige aos snapshots.

Em uma simulação de deslocamento com RTT 60 ms e snapshots de 30 Hz,
o atraso visual médio equivalente caiu de 108,9 para 18,1 ms (teste
`ClientVisualRegression`), não uma medição de Wi-Fi real. O teste de dois
loops reais por UDP local verifica cadência, ping e entrega de direção
(`LanLoopRegression`); `LatencyNetRegression` cobre estado, latência e
reordenação e fila de snapshots sob contenção. `HostLatencyRegression` trava
o host e verifica eco UDP separado (9 ms), fila do comando (375 ms) e
recuperação imediata da direção após liberar a trava. São testes artificiais,
não medidas de aparelhos reais. Na sobrecarga extrema, somente os efeitos
antigos dos snapshots descartados podem se perder; o estado mais recente
prevalece. Em uma simulação de RTT 128 ms com fila de host de 20 ms, a própria figura
começou a se mover visualmente cerca de 100 ms antes da aplicação real do
comando no host, sem recuo perceptível no teste de direção contínua
(`HighLatencyVisualRegression`). Isso não reduz o tempo de trânsito real
nem antecipa dano/poderes. A melhoria de ping deve ser medida nos celulares
dos jogadores.

## Configurações (v3.7)

No menu principal, abra **CONFIGURAÇÕES**. O volume da música e dos efeitos
tem controles separados de 0 a 100%, preservados entre sessões; o controle
SOM geral continua disponível e não apaga esses valores. **Gráficos simples**
mantém robôs/arena 3D no Android com iluminação e sombras simplificadas,
sem a maior parte do pós-processamento; **Avançados** (padrão) mantém a
qualidade visual v3.6. No PC/iOS, o modo simples reduz partículas e efeitos.

**Diagnóstico de rede**: conecte dois aparelhos à mesma Wi-Fi, inicie o
servidor em um e digite seu IPv4 no cliente do outro. O teste envia 30
datagramas de 704 bytes por segundo, em UDP 47779, com eco de tamanho igual,
sem carregar uma partida. Exibe RTT atual/mínimo/médio/P95/pico, jitter,
perdas após timeout de 2 s e contadores; no servidor, RTT/perda são a
telemetria enviada pelo cliente, e intervalo de chegada e contadores de
eco são medidos no próprio host. RTT e jitter usam os últimos 900 ecos
(cerca de 30 s em rede saudável). Compare pelo menos 30–60 segundos
com o modo Wi-Fi de baixa latência ON e OFF em ambos os aparelhos,
parando e reiniciando os testes; pode também usar hotspot e alternar
os papéis. WI-FI LL ✓ indica solicitação ativa, não suporte garantido
pelo driver. Ao voltar ou minimizar, o teste e o Wi-Fi lock são encerrados.
As medições são de ida e volta e incluem filas/OS/escalonamento, não
medem precisamente a latência unidirecional ou do jogo.

## Atualizações no Android

A partir da v3.7, a tela CONFIGURAÇÕES é a única que consulta o release público mais recente do
GitHub em segundo plano, sem conta nem token. Também é possível tocar em
**VERIFICAR ATUALIZAÇÕES**. O jogo só oferece uma versão estável mais nova, e não
interrompe partidas. O usuário escolhe **BAIXAR** e, depois de verificar
tamanho, SHA-256, nome do pacote, versão e assinatura oficial, **INSTALAR**.
Na primeira vez no Android 8+, o sistema pode pedir que o usuário permita
instalar apps a partir do Smash; a instalação final exige confirmação do
instalador nativo. O jogo não se atualiza sozinho nem desinstala a versão
anterior. Não é necessário liberar acesso a todos os arquivos do aparelho.

O atualizador aceita o ativo oficial `smash-vX.Y.apk` com metadados de SHA-256
do GitHub. Versões publicadas com a mesma chave oficial preservam os dados
do app. Se o aparelho estiver offline, o jogo funciona sem atualização.
O recurso é exclusivo da edição Android. Para testar a parte de consulta e
integridade em uma JVM, compile `tools/UpdateReleaseRegression.java`,
`Game.java` e `UpdateRelease.java` com o JAR de org.json no classpath (o app
usa o org.json nativo do Android). O teste também aceita dois argumentos:
o JSON de `releases/latest` e o APK correspondente; acrescente `--live`
para verificar o HTTPS diretamente.

## Gerar o pacote Windows no Linux

Use JDK 17+, Bash, curl, zip, unzip, Python 3 com Pillow e MinGW-w64 x64
(GCC e windres). Execute `./build-windows.sh` na raiz. Na primeira execução
o script baixa o Zulu OpenJDK 17 para Windows e verifica o SHA-256 do ZIP.
O pacote final fica na raiz. A opção `--jar` compila apenas a aplicação Java
com o JDK local, sem baixar o runtime ou exigir SDK Android e MinGW.

Para testar a edição de PC no Linux, use um perfil de teste e deixe a porta
UDP 47778 livre para o teste com dois participantes.

```bash
./build-windows.sh --jar
jar=build/windows/SMASH/smash.jar
javac -encoding UTF-8 -cp "$jar" -d build/tests tools/{Regression,DesktopRegression,LanRegression}.java
java -Djava.awt.headless=true -cp "$jar:build/tests" com.bruno.smash.DesktopRegression
java -cp "$jar:build/tests" com.bruno.smash.LanRegression
```

## Como gerar o APK

Instale o JDK 17 ou superior e o Android SDK com a plataforma Android 34 e
Build Tools 34.0.0 (com JDK 17) ou uma versão mais recente. Defina `ANDROID_HOME` com o caminho do SDK e deixe o JDK
no `PATH` ou defina `JAVA_HOME`. Instale também o utilitário `zip`.

No Linux, configure primeiro a chave oficial conforme abaixo e execute na raiz do projeto

```bash
bash ./build-manual.sh
```

Com JDK 21, se o D8 do Build Tools 34 falhar, use o Build Tools 36.1.0:

```bash
ANDROID_BUILD_TOOLS_VERSION=36.1.0 bash ./build-manual.sh
```

O script verifica a assinatura e gera `smash-v3.9.apk`
na raiz. Para configurar o editor, veja o [guia do VS Code](README-VSCODE.md).

**Para manter o nickname e a pontuação**, atualize o jogo por cima da instalação
atual com um APK assinado pela mesma chave. Desinstalar e instalar de novo
gera outro identificador e perde o vínculo com os pontos anteriores.

## Assinar o APK sem depender de uma máquina específica

Para uma distribuição estável, conserve uma única keystore privada e assine as versões
com ela. Uma atualização exige o mesmo ID do aplicativo e assinatura compatível.
O script aceita estes parâmetros, sem salvar senhas no repositório:

```bash
export SMASH_KEYSTORE="$HOME/chaves/smash-signing-key.p12"
export SMASH_KEY_ALIAS=smash
read -rs -p "Senha da keystore: " SMASH_STORE_PASS; echo
export SMASH_STORE_PASS
ANDROID_BUILD_TOOLS_VERSION=36.1.0 bash ./build-manual.sh
unset SMASH_STORE_PASS SMASH_KEY_PASS
```

Se a chave interna tiver outra senha, configure também `SMASH_KEY_PASS`.
Por padrão, o script procura `$HOME/chaves/smash-signing-key.p12` e solicita
a senha interativamente se ela não estiver definida. Use
`bash ./build-manual.sh --check-key` para verificar a chave sem compilar.
A impressão digital do certificado deve ser a mesma da versão oficial 2.0.
Uma chave ausente, errada ou um certificado divergente interrompe o build:
nenhuma chave nova será gerada para um APK de distribuição.

Para testes intencionais sem a chave oficial, `SMASH_DEBUG_BUILD=1 bash ./build-manual.sh`
gera um APK separado com sufixo `-debug`. Não publique esse arquivo nem tente
instalá-lo por cima de um release assinado com outra chave.

O arquivo da chave e as senhas **nunca** devem entrar no código-fonte, no
release ou nos artefatos. Guarde uma cópia privada da keystore; o GitHub
não permite recuperar o valor de um Actions Secret pela API.

## Builds Android e Windows pelo GitHub Actions

No repositório, abra **Actions → Android - APK assinado → Run workflow**,
escolha a branch `main` e execute. O disparo continua manual. Cada execução
gera em paralelo o APK assinado e o ZIP portátil para Windows x64 com Java
incluído. Os dois ficam disponíveis separadamente em **Artifacts** por 7 dias.
Somente o build Android tem acesso aos segredos `SMASH_KEYSTORE_B64` e
`SMASH_STORE_PASS`. Ele assina o APK com a chave oficial e valida o certificado.

Marque `publish_release` apenas para uma versão inédita. Após o sucesso dos
dois builds, o workflow anexa o APK e o ZIP ao mesmo rascunho, confirma o
envio dos dois arquivos e publica o release com a tag da versão do código.
Os releases anteriores são preservados.
O APK compilado localmente com a mesma chave tem a mesma identidade de assinatura.

## Gráficos 3D

No Android, a arena usa OpenGL ES 2.0, malhas tridimensionais de robôs, arena,
obstáculos e objetos de combate, teste de profundidade e materiais procedurais.
A versão 3.1 usa um mapa RGBA de 128×128 gerado uma vez: normal tangente (RG),
rugosidade (B) e variação de superfície (A). Luz dourada baixa, preenchimento
frio, BRDF microfacet, reflexos de ambiente e reflexos planares dos robôs/obstáculos
no piso. Sombras direcionais suaves e oclusão de contato/local aproximam AO;
transmissão difusa envolvente simula subsurface scattering em partes pintadas
e poliméricas. A neblina é uma aproximação analítica por altura com espalhamento
da luz. Bloom de resolução reduzida, motion blur localizado por movimento dos
robôs e tone mapping ACES aproximado são aplicados antes do HUD, que fica nítido.
O HDR usa armazenamento linear compacto em RGBA8, sem exigir extensões de
meia precisão. Resolução interna adaptativa (lado maior de 1280/1024/768/640),
bloom a 1/4 e reflexos a 1/3; se os alvos de renderização falharem, mantém a
iluminação direta sem pós-processamento. Os buffers de vértices são enviados
à GPU uma única vez por contexto e a simulação publica snapshots pequenos.
A câmera ortográfica oblíqua mantém a correspondência com a arena física e HUD.
A meta de 60 FPS desconta a duração da atualização; o HUD exibe FPS medidos na UI.
O modo compatível Canvas e as outras plataformas usam renders das mesmas malhas 3D,
com arena estática e retratos atualizados; os efeitos em tempo real são do Android GLES2;
a simulação, a rede e os controles são compartilhados e não foram reescritos.
Em Android que não inicializar GL, o renderer Canvas continua disponível.

### Trilha sonora — Forjas de Aço (v3.4)

Três músicas instrumentais originais em estéreo, com arranjos diferentes de
sintetizadores, bateria, baixo e orquestra híbrida:

- **Forja elétrica** — 126 BPM, 1 min 17,5 s; batida industrial e sintetizadores.
- **Circuito de fuga** — 144 BPM, 1 min 08 s; breakbeat mais acelerado.
- **Horizonte de ferro** — 112 BPM, 1 min 18,5 s; atmosfera e metais híbridos.

As faixas Vorbis em `res/raw/musica_*.ogg` ocupam cerca de 2 MiB e tocam em
ordem aleatória, sem repetir a faixa anterior. A música antiga só é usada
como reserva quando a nova trilha não está disponível. O menu e o combate
mantêm volumes próprios, com mudo e pausa. Há efeitos sonoros novos para os
superpoderes, coletas e COMBO. `tools/gerar_trilhas.py` reproduz as composições
originais com NumPy, SciPy e FFmpeg, sem amostras externas.

O build Windows/iOS converte as três faixas para WAV usando FFmpeg quando
disponível; sem FFmpeg, usa a trilha legada. Os WAVs de música convertidos são
artefatos locais, não arquivos grandes versionados. No Android, os OGGs são
usados diretamente.

### Efeitos visuais de combate (v3.4)

Os poderes têm efeitos próprios em camadas — brilhos, faíscas direcionais,
fumaça texturizada, raios ramificados, ondas de choque, rastro do míssil,
escudos distintos, espirais e efeitos de impacto. São desenhados em uma
camada compartilhada por cima da arena; não alteram dano, alcance, recarga
ou o protocolo de jogo. Texturas pequenas em cache, reutilização de objetos
de partículas e limites globais de efeitos mantêm o custo controlado (320 partículas, 28 pulsos). Em desempenho sustentado abaixo de 40 FPS, o efeito reduz o orçamento para 180 partículas e simplifica detalhes; recupera a qualidade quando a taxa volta a 50 FPS. As sete texturas são geradas por `tools/gerar_vfx.py`. `tools/VfxRegression.java` testa as imagens de cada poder, a limpeza entre rounds, os limites e a recuperação de qualidade. `python3 tools/test_trilhas.py` testa os recursos de áudio e a rotação.

### Teste gráfico sem Android
No Linux com EGL/GLES2 Mesa, Python, NumPy e Pillow:
```bash
mkdir -p /tmp/smash-lighting/classes /tmp/smash-lighting/assets
javac -d /tmp/smash-lighting/classes app/src/main/java/com/bruno/smash/{ArenaLighting,ArenaModels}.java tools/LightingRegression.java
java -cp /tmp/smash-lighting/classes com.bruno.smash.LightingRegression /tmp/smash-lighting/assets
python tools/test-lighting-egl.py /tmp/smash-lighting/assets build/lighting-tests
```
O teste compila os shaders reais, renderiza a cena com e sem pós-processamento
e verifica diferenças de pixels e erros de GL. Não mede FPS de um aparelho físico.
Passe `--export-art` somente quando desejar regenerar os retratos e piso estático.

## Testes sem Android SDK

Com JDK 17 ou superior, execute na raiz do projeto com o Bash.

```
javac --release 11 -encoding UTF-8 -d build/tests -sourcepath app/src/main/java tools/Regression.java
java -cp build/tests com.bruno.smash.Regression
```

O teste usa UDP em `127.0.0.1` para a entrada na sala. A descoberta por Wi-Fi,
os controles e a sincronização entre aparelhos precisam de testes em celulares.

## Arquitetura

Android e Windows compilam diretamente os mesmos arquivos Java em
`app/src/main/java/com/bruno/smash` e usam as imagens e sons de `app/src/main/res`.
Somente `Platform.java` e `Audio.java` têm implementações diferentes. O PC usa
Swing e Java Sound. A pasta `desktop/graphics` implementa em Java2D as operações
de Canvas usadas pelas telas compartilhadas. O lançador nativo fica em `desktop/launcher.c`.

- `Game.java` — simulação autoritativa (física simples, colisões com dano, poderes,
  projéteis, minas, IA dos robôs de treino, regras de placar/campeão).
- `Net.java` — rede local por UDP: descoberta por broadcast (porta 47777), jogo na
  porta 47778. Host autoritativo: clientes enviam inputs, host simula e transmite o
  estado a 30 Hz; cliente interpola e prevê apenas a posição visual. Handshake confere a versão.
  Timeout de 7 s trata desconexão sem travar a partida dos outros.
- `MainActivity.java` — telas (menu, scan, lobby, treino, arena), renderização Canvas,
  HUD, joystick/botões touch, partículas, tremida de tela.
- `Audio.java` — trilha em rotação (MediaPlayer) + SFX (SoundPool), botão de mudo.
- `Score.java` — tabela de pontuação do multiplayer (identidade por UUID de
  instalação, merge maior-vence, anti-duplicação por ID de partida).
- `Nickname.java` — escolha do nickname (v1.4): flag de primeira escolha,
  validação do campo e extração do nome do dono do nome do
  dispositivo/Bluetooth, sem permissão invasiva.
- Assets gerados por script em `tools/`: `gerar_sprites.py` (16 sprites de robôs
  4 tipos × 4 cores, piso da arena, fundo do menu, ícone — PIL) e `gerar_audio.py`
  (música agressiva em loop + 14 SFX sintetizados em WAV).
- Nome do piloto, último robô, mudo, ID do celular e tabela de pontuação ficam
  salvos no Android em SharedPreferences e no PC em `jogo.properties`.

## Revisão local após a v1.6

- O host ignora movimento e poderes de partidas anteriores. Ao liberar uma vaga, descarta a sequência de escolha de robô do antigo jogador. A verificação de desconexão por inatividade usa a mesma trava da simulação.
- Mesmo nos rounds extras, o campeão precisa de pelo menos duas vitórias e liderança isolada.
- O script de build confere as ferramentas antes de limpar a pasta de trabalho e verifica a assinatura antes de substituir o APK.

## Histórico de versões

- **v3.9** (versionCode 30, 02/01/2027) — Multiplayer exige pelo menos dois humanos conectados, inclusive com preenchimento por bots. Bots têm o dobro de HP, cada um percebe power-ups com atraso aleatório independente de 0–2 s; melhor de 3/5 no treino e no lobby; novos itens de raio global (12 de dano base) e lentidão global (50% por 4 s), excluindo o coletor.
- **v3.8** (versionCode 29, 29/12/2026) — Corrige início do cliente de diagnóstico LAN no Android: criação, bind, envio e recepção em thread de rede, UDP não conectado com filtro explícito de origem/nonce e erros com etapa/classe.
- **v3.7** (versionCode 28, 29/12/2026) — Configurações: volumes independentes, gráficos simples/avançados, diagnóstico LAN UDP e atualização movida para o submenu.
- **v3.6** (versionCode 27, 27/12/2026) — Modo Wi-Fi de baixa latência Android durante LAN, eco UDP independente de desenho, fila de comandos no anfitrião limitada, métrica HOST separada e previsão local contínua.
- **v3.5** (versionCode 26, 27/12/2026) — Ping no HUD, 30 Hz de snapshots, entrada imediata, serialização compacta, previsão visual limitada e melhorias no cliente LAN.
- **v3.4** (versionCode 25, 27/12/2026) — Três músicas originais modernas em rotação sem repetição, novos sons e efeitos visuais de poderes, partículas limitadas e botão SAIR DO JOGO no menu (Android e Windows).
- **v3.3** (versionCode 24, 27/12/2026) — Atualizador Android via GitHub Releases: consulta no menu, download confirmado, SHA-256, pacote, versão e certificado oficial verificados; instalação confirmada pelo sistema.
- **v3.2** (versionCode 23, 27/12/2026) — Controles compactos em telas grandes/alta resolução, power-ups ativados por padrão e COMBO opcional (desligado por padrão) no treino e multiplayer; quando habilitado, recarga independente de 26 s para todos os participantes.
- **v3.1** (versionCode 22, 27/12/2026) — Materiais procedurais com normal e roughness, iluminação golden hour, sombras suaves, AO/SSS aproximados, reflexos planares/ambiente, neblina de altura, bloom, motion blur localizado, ACES e resolução adaptativa.
- **v3.0** (versionCode 21, 27/12/2026) — Removido o COMBO; permanecem três poderes individuais. Direcional liberado durante a contagem, com movimento e poderes bloqueados até a largada.
- **v2.9** (versionCode 20, 26/12/2026) — O COMBO recarrega de forma independente; não consome os outros poderes e preserva os tempos restantes.
- **v2.8** (versionCode 19, 26/12/2026) — COMBO roxo (3 em 1) específico de cada chassi, recarga de 26 s, IA e LAN.
- **v2.7** (versionCode 18, 25/12/2026) — Terceiro poder exclusivo de cada robô, com efeitos, recarga, IA e sincronização LAN. O poder de tempo continua removido.
- **v2.6** (versionCode 17, 25/12/2026) — Retirado o poder de parar o tempo de todos os robôs; dois poderes originais por robô, mantida a IA difícil com desvio de espinhos.
- **v2.5** (versionCode 16, 25/12/2026) — Todos os robôs têm TEMPO, mesmas duração e recarga, com breve intervalo entre ativações; nível difícil mais preciso e reativo, com rotas que evitam rodas de espinhos.
- **v2.4** (versionCode 15, 25/12/2026) — Lançador mantém míssil e mina e ganha TEMPO (tecla L no PC): suspende os demais robôs e a arena por 2,5 s, recarga de 18 s, sincronizado na LAN.
- **v2.3** (versionCode 14, 25/12/2026) — Obstáculos ligados por padrão no multiplayer; opção para preencher vagas livres com bots ao iniciar (vagas continuam abertas antes da partida). Power-ups opcionais nos dois modos: coração +18 HP até o máximo, escudo de 18 pontos que absorve 55% do golpe até acabar ou expirar em 8 s; itens surgem a intervalos aleatórios de 5–10 s, longe de todos, e somem após 6 s sem coleta. Partidas sem outro humano não pontuam.
- **v2.2** (versionCode 13, 24/12/2026) — Nomes retirados da área dos robôs (as cores, barras de vida e legenda superior continuam); botão de pausa e pausa automática ao minimizar o treinamento, com retomada manual. Multiplayer não pausa.
- **v2.1** (versionCode 12, 24/12/2026) — Centro de treinamento reorganizado, obstáculos ativados por padrão, minas identificadas pela cor do dono e martelada vertical frontal de alto dano com preparação, impacto e recuperação.
- **v2.0** (versionCode 11, 24/12/2026) — Nova direção visual industrial
  futurista, menus e seleção de robôs reformulados, arena e robôs 3D em tempo
  real no Android, iluminação e HUD modernizados. Modo compatível com arte 3D
  renderizada. Preparação para playlist aleatória com faixa legada preservada.
  Configuração de chave estável para builds manuais; sem GitHub Actions Android.

- **v1.9** (versionCode 10, 23/12/2026) — Treino com obstáculos opcionais
  e IA em três níveis: fácil reage mais devagar, movimenta-se mais lentamente
  e erra mais; médio mantém a IA anterior; difícil reage mais rápido,
  antecipa melhor o movimento e usa poderes com mais frequência. Vida, dano
  e recarga dos robôs não mudam. Os APKs e ZIPs finais do Windows na raiz
  podem ser adicionados ao Git, sem incluir pastas intermediárias de build.

- **v1.8** (versionCode 9, 22/12/2026) — A partida termina em dois rounds
  quando o mesmo jogador vence os dois, tanto no treino quanto na LAN.
  No PC, o jogo reutiliza os fundos redimensionados e ajusta a espera entre
  quadros para buscar 60 FPS.
- **v1.7** (versionCode 8, 22/12/2026) — A largada aproveita as confirmações
  do lobby. O Tesla mostra o alcance do arco em azul (330 unidades no primeiro
  choque e 260 por salto) e o do EMP em violeta (270 unidades).
  Com obstáculos ligados, o host sorteia de um a três a cada round. Muros
  bloqueiam robôs e mísseis. Motores com espinhos empurram e causam 12 de dano.
  A placa de fogo dá um aviso de 0,85 s e dispara uma vez, causando 22 de dano
  a quem estiver com o centro do robô sobre ela. A recarga dura 2,5 s.
  Os obstáculos começam desligados e a opção é mantida nas revanches.
- **v1.6** (versionCode 7, 20/12/2026) — preparação de 15 s ao iniciar a
  partida no multiplayer: todo mundo escolhe o robô e aceita a entrada;
  quem não aceitar entra forçado com o robô selecionado.
- **v1.5** (versionCode 6, 20/12/2026) — correção do início da partida no
  multiplayer (cliente ficava preso no lobby) + layout do lobby sem
  sobreposição.
- **v1.4** (versionCode 5, 20/12/2026) — escolha do nickname na primeira
  abertura, com sugestão automática do nome do dono do aparelho.
- **v1.3** (versionCode 4, 20/12/2026) — contador de pontuação do multiplayer
  com tabela unificada entre celulares.
- **v1.2** (versionCode 3, 20/12/2026) — destroço do robô morto na camada do chão.
- **v1.1** (versionCode 2, 20/12/2026) — correção de crash durante a partida (relatado
  pelo Bruno no treino contra IA) + acentuação completa dos textos.
- **v1.0** (versionCode 1, 20/12/2026) — primeira versão completa.

### Preparação de 15 s (v1.6)

Pedido do Bruno após a primeira partida LAN completa (v1.5, Rafael venceu de
2 a 1 e o ponto contou): o host tocava INICIAR e a partida começava na hora,
sem o convidado ter tempo de escolher o robô. Agora, como num multiplayer
normal:

- Host toca **INICIAR PARTIDA** e abre a **preparação de 15 s** no lobby,
  visível para todos: título "PREPARAÇÃO — A PARTIDA COMEÇA EM Xs" (fica
  vermelho nos últimos 3 s, com bip), barra do tempo restante e instrução.
  O relógio é o do host, transmitido no `LOBBY`/`STATE` 4x/s — cliente que
  perder pacotes entra na preparação pelo estado periódico, como na v1.5.
- Durante os 15 s, cada jogador (inclusive o host) pode trocar o robô e toca
  **ACEITAR E ENTRAR**. Quem aceitou aparece com ✓ na linha de jogadores e o
  botão vira "PRONTO ✓ — AGUARDANDO OS OUTROS" (tocar desfaz). **Trocar de
  robô depois de aceitar desmarca o pronto** — precisa aceitar de novo com o
  robô novo. O `SET` (robô/pronto) leva sequência, então pacote fora de ordem
  não desfaz um aceite/troca mais novo.
- **Todos aceitando, a partida começa na hora** (contagem 3-2-1-SMASH!),
  sem esperar o relógio zerar. **O tempo acabando, quem não aceitou é
  forçado a entrar com o robô que estiver selecionado** — ninguém fica de
  fora nem preso no lobby. A entrada na arena continua garantida pelos
  mecanismos da v1.5 (cliente segue a fase transmitida, host aguarda ACK
  com "Aguardando X entrar...").
- O host pode **CANCELAR** a preparação e voltar ao lobby normal. O ID da
  partida só nasce quando a partida realmente começa, então cancelar não
  gera partida nem ponto (anti-duplicação intacta). Revanche passa pelo
  mesmo fluxo quando o host iniciar de novo. Quem tentar entrar na sala
  durante a preparação é recusado com aviso; quem já estava e reconectar
  volta para o slot dele. Se sobrar menos de 2 humanos conectados, a
  preparação espera o relógio (reconexão) e cancela no fim se continuar
  assim. Treino contra IA não muda: começa instantâneo, sem os 15 s.

### Correção da v1.5 (início da partida + layout do lobby)

Primeiro teste multiplayer real do Bruno (host) com o Rafael (cliente): a
descoberta/lobby funcionaram, mas ao tocar INICIAR PARTIDA só o host entrou
na arena; o cliente ficou preso na tela de escolha de robô e o robô dele
ficou parado. **Causa raiz**: a transição lobby → arena no cliente só
acontecia ao receber o pacote `LOBBY`, que o host enviava **uma única vez**
ao iniciar. Se esse pacote UDP se perdesse (ou chegasse um `LOBBY` antigo
depois), o cliente recebia o `STATE` a 25 Hz — a fase no objeto do jogo até
mudava — mas nada disparava a troca de tela, e ele ficava no lobby para
sempre (o `PING` de 1 s mantinha a conexão viva, então nem timeout havia).

Correção (entrada na partida garantida por vários caminhos):
- O cliente sincroniza a tela com a fase transmitida ao receber `LOBBY`,
  ao receber `STATE` e a cada frame do loop: estado de partida em andamento
  tira o cliente do lobby e coloca na arena, sincronizando contagem/round.
- O host **segura a contagem congelada** até cada cliente confirmar que
  entrou (ACK: `IN` explícito e o `INPUT` periódico, ambos com o ID da
  partida — ACK de partida antiga não libera a nova). Enquanto espera,
  retransmite lobby+estado a cada 0,25 s e mostra "Aguardando [nome]
  entrar..." com botão VOLTAR AO LOBBY. Se alguém não entrar em 8 s, começa
  mesmo assim avisando, e o atrasado entra ao receber o estado.
- Cliente no lobby pinga a cada 1 s; se a partida já começou, o host
  responde com lobby+estado atuais (resgate automático). O mesmo vale para
  `SET` e para o caminho inverso (cliente na arena, host de volta ao lobby
  na revanche). Host retransmite o lobby 1x/s no lobby e durante a partida.
- Pacotes `LOBBY`/`STATE` levam número de sequência monotônico; o cliente
  ignora pacote velho/fora de ordem (um `LOBBY` atrasado não joga ninguém
  de volta ao lobby). Anti-duplicação de ponto por ID de partida intacta.

Layout (screenshot do lobby com "Brunao" e "Rafinha fofo", ambos LANÇADOR):
- Linha de jogadores: cada slot na coluna do card acima (largura fixa de
  1/4 da área útil), círculo/✓ dentro do slot, texto medido — fonte
  encolhe um pouco e o nickname trunca com reticências preservando robô e
  ✓; "★ N na pontuação" e "aguardando..." idem. Nada invade o vizinho.
- Aviso temporário ("X entrou na sala!") virou faixa com fundo
  semitransparente em posição própria por tela (no lobby, entre os
  jogadores e o botão INICIAR), sem sobrepor o rodapé.
- Rodapé de regras centrado na área livre à direita do botão SAIR,
  medido/truncado. Mesmo truncamento aplicado a: botões em geral, lista de
  salas (nome do host, preservando jogadores/versão), tabela de pontuação
  (nickname sem invadir o ★), tela de campeão/fim de round (fonte encolhe
  para caber), chips do HUD e placa de nome sobre o robô.

### Nickname na primeira abertura (v1.4)

Pedido do Bruno: ao iniciar o jogo pela primeira vez (inclusive na primeira
vez com esta versão, para quem já tinha o jogo), pedir o nickname; depois não
pedir de novo, mas deixar editar; e tentar adiantar o nome do dono do celular.

- **Quando pede**: na primeira abertura da v1.4 aparece "Bem-vindo ao
  S.M.A.S.H.!" com campo editável e botão JOGAR COM ESSE NOME, antes do menu
  (não dá para pular sem confirmar; o aviso de erro anterior, se houver,
  espera a confirmação). A flag `nome_escolhido` (SharedPreferences) só é
  marcada ao confirmar — fechar o app sem confirmar faz pedir de novo na
  próxima abertura; depois de confirmar, abre direto no menu.
- **Pré-preenchimento**: se já havia nickname salvo de versão anterior, o
  campo vem com ele. Senão, o jogo tenta sugerir o nome do dono registrado no
  aparelho, sem pedir permissão nenhuma, nesta ordem: nome do dispositivo
  (`Settings.Global` `device_name`), nome do Bluetooth
  (`BluetoothAdapter.getName()` — em Android 12+ sem permissão de Bluetooth
  lança `SecurityException`, capturada sem pedir a permissão) e
  `bluetooth_name` das configurações. A extração (`Nickname.java`, lógica
  pura) entende "Galaxy de Bruno" → Bruno, "Celular da Maria Clara" → Maria
  Clara, "Bruno's Galaxy" → Bruno; se for só modelo ("SM-S918B",
  "Galaxy S23", "iPhone"), não há sugestão e o campo vem vazio. A sugestão é
  só pré-preenchimento: dá para apagar e escrever outro (limite de 14
  caracteres, como o nickname sempre teve; confirmar vazio usa a
  sugestão/nome atual e, sem fallback, o diálogo continua aberto).
- **Editar depois**: no menu principal, o botão "Nickname: X ✎ EDITAR" abre o
  mesmo diálogo. Trocar o nome mantém os pontos (mesmo ID interno) e a tabela
  sincroniza o nome novo com os outros celulares, como na v1.3. O nickname é
  o mesmo no lobby, na arena e na tabela de pontuação.

### Pontuação do multiplayer (v1.3)

Pedido do Bruno: contador de partidas vencidas, só em multiplayer com pessoas.

- **Identidade**: na primeira abertura da v1.3, o jogo gera um **UUID aleatório**
  e guarda internamente (SharedPreferences). É esse ID que identifica o celular
  nos bastidores — nunca aparece na tela, que mostra só o nickname. Não usa
  IMEI/serial/MAC/Android ID: o UUID é único, estável enquanto o app estiver
  instalado e não pede permissão invasiva. **Reinstalar o jogo gera um ID novo**
  (o vínculo com os pontos antigos se perde; os outros celulares mantêm a
  entrada antiga na tabela deles).
- **Quando soma**: vencer uma **partida completa** (campeão da melhor de 3 ou 5) em
  multiplayer LAN com 2+ pessoas = **+1** no celular do campeão. Começa em 0 e
  acumula (1, 2, 3, 4...). Round não conta. **Treino contra IA não conta nada**
  e bots nunca entram na tabela.
- **Anti-duplicação**: cada partida LAN tem um ID único (gerado pelo host ao
  iniciar; revanche gera outro e conta de novo). Cada celular guarda os IDs já
  contabilizados, então reconexão ou revisitar a tela de campeão nunca soma
  duas vezes a mesma partida.
- **Tabela unificada/sincronização**: cada celular guarda a tabela inteira que
  conhece (ID → nickname mais recente, vitórias, carimbo). Ao entrar no lobby,
  durante a partida (a cada 3 s), ao sair o campeão e ao trocar o nickname, os
  celulares trocam as tabelas (mensagem UDP `SCORE`, em partes de ~2,8 KB, no
  máximo 50 entradas — maiores pontuações + o próprio jogador) e fazem merge:
  para cada ID vale o **maior número de vitórias** conhecido e o **nickname do
  carimbo mais recente**. Quem jogou com A e depois com B propaga os pontos de
  A para B; todos convergem para a mesma tabela. O campeão transmite a tabela
  atualizada na hora, então todos veem o +1 sem reconectar. Tabelas só
  sincronizam quando os celulares se encontram na mesma rede/partida.
- **Onde aparece**: botão **PONTUAÇÃO** no menu (tabela ordenada com posição,
  nickname e ★ vitórias, linha do próprio jogador destacada; se nunca jogou
  multiplayer, mostra você com 0 e a explicação), pontos de cada um no **lobby**
  e **pontuação total** na tela de campeão.
- **Persistência**: ID, tabela e partidas contabilizadas sobrevivem a fechar o
  app e a instalar versão nova por cima (SharedPreferences). Trocar o nickname
  atualiza o nome na tabela mantendo os pontos (mesmo ID).
- Implementação: `Score.java` (lógica pura, testável headless); `Net.java`
  carrega o ID no `JOIN`/`LOBBY`, o ID da partida no `LOBBY`/`STATE` e a
  mensagem `SCORE`; tudo sob a trava única `stateLock` da v1.1.

### Ajuste da v1.2 (destroço no chão)

Pedido do Bruno após testar a v1.1: o sprite do robô morto ficava por cima do robô
vivo ao passar através dele. Agora, ao explodir, o robô vira um destroço no chão —
marca de queimado + sprite escurecido na posição/ângulo da morte, anel fraco da cor
do jogador e fumaça — desenhado numa camada abaixo de minas, partículas e robôs
vivos (quem passa por cima aparece por cima). O destroço fica ~4 s e some com
fade-out no último ~1 s (fumaça acompanha o fade); sem colisão e sem nome/barra de
vida. Nasce do evento de explosão, que host, treino e clientes LAN já recebem
(sem mudança de protocolo), com reserva pela transição vivo→morto caso um pacote
UDP se perca no cliente; deduplicação por slot e teto de 8 destroços. Limpa ao
virar o round ou sair da partida. Tudo sob a mesma trava única (`stateLock`) da v1.1.

### Correção da v1.1 (crash)

Causa: as listas de projéteis, minas, eventos, partículas e textos flutuantes eram
mutadas pela thread do loop do jogo enquanto a thread de UI iterava as mesmas listas
para desenhar, sem trava comum — `ConcurrentModificationException` no meio da partida
(reproduzido headless em ~6 s simulando o padrão da v1.0). Correção: trava única de
estado (`stateLock`) cobrindo loop, desenho, toque, callbacks e rede (Net recebe a
mesma trava). Blindagem extra: exceção num frame do loop/desenho/toque é registrada e
o jogo continua; crash fatal grava o stack trace em `ultimo_erro.txt` (arquivo interno)
e na próxima abertura o jogo mostra um aviso com botão COPIAR ERRO para mandar à Muse.
Também: `String.repeat` (só Android 13+) trocado por helper compatível, guardas de
NaN/dt/índice de cor, campeão com 0 vitórias (todos os rounds empatados) corrigido,
áudio defensivo após release, e acentuação em todos os textos (FÚRIA É O CAMPEÃO!,
vitória(s), LANÇADOR, MÍSSIL, VOCÊ, VERSÃO etc.), com compilação UTF-8 conferida no dex.
## Testes feitos

- Compilação limpa e assinatura verificada; manifest/permissões conferidos
  (INTERNET, ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE, CHANGE_WIFI_MULTICAST_STATE).
- Teste headless das regras de campeão (melhor de 3/5 + desempates) e simulação de
  partidas completas IA × IA (4 robôs): partidas terminam em ~3 rounds, ~70 s simulados.
- v1.1: 300 partidas headless (2–4 robôs, todos os tipos, humano aleatório em metade)
  sem exceção/NaN antes e depois da correção; estresse de concorrência reproduziu o
  crash da v1.0 (CME na thread de UI) e rodou 60 s limpo com a trava única da v1.1.
- v1.2: 120 partidas headless IA × IA (2–4 robôs, todos os tipos), 726 mortes/
  explosões, média de 3,02 rounds/partida, sem exceção/NaN e sempre com campeão;
  lógica de vida do destroço conferida (expira em ~4 s, teto de 8).
- v1.3: 25 testes headless da pontuação, todos passando — começo em 0, campeão
  soma exatamente +1, anti-duplicação por ID de partida (inclusive após
  salvar/carregar), revanche conta de novo, sincronização A↔B, propagação
  A→B→C, maior valor vence (tabela velha não rebaixa), nickname mais recente
  vence mantendo pontos, ordenação, treino sem ID de partida não soma nem
  adiciona bots, sync limitado a 50 entradas sempre incluindo o próprio
  jogador e o líder; regressão de 60 partidas IA × IA sem exceção. Strings
  acentuadas conferidas no dex (PONTUAÇÃO, Pontuação total, É O CAMPEÃO).
- v1.4: 35 testes headless do nickname, todos passando — extração de nome de
  "Galaxy de Bruno", "Galaxy S23 Ultra de Bruno Silva", "Celular do Bruno",
  "Telefone da Maria Clara", "Bruno's Galaxy"/"Bruno’s iPhone", nome puro de
  Bluetooth; sem sugestão para "SM-S918B", "Galaxy S23", "iPhone",
  "Pixel 8 Pro", "Android", "Meu celular", "Moto G84", "Redmi Note 13";
  prioridade dispositivo > Bluetooth; flag de primeira escolha (pede uma vez,
  depois não); valor inicial salvo > sugestão > vazio; confirmar vazio usa o
  fallback e sem fallback não confirma; corte de 14 sem partir palavra.
  Regressão de 60 partidas IA × IA sem exceção e sempre com campeão.
  Permissões conferidas no APK: nenhuma nova (sem permissão de Bluetooth).
- v1.5: 27 testes headless, todos passando — protocolo simulado entregando
  os pacotes aos tratadores de mensagem (a sandbox bloqueia envio UDP):
  cliente entra na partida só com `STATE` quando o `LOBBY` de início se
  perde, ACK de entrada via `INPUT`/`IN` libera a contagem do host, ACK de
  partida antiga não libera a nova, pacote velho/fora de ordem ignorado,
  `PING` de cliente preso no lobby gera resposta lobby+estado, revanche
  volta ao lobby e entra de novo com ID novo; pontuação não soma duas
  vezes a mesma partida; regressão de 60 partidas IA × IA com campeão;
  medição de texto do pior caso do slot do lobby (nickname de 14 caracteres
  largos + LANÇADOR + ✓) cabendo na coluna em 2400×1080 e 1280×720.
- v1.6: 28 testes headless, todos passando — preparação expira em ~15 s e
  força a entrada com o robô selecionado, todos aceitando começa antes do
  relógio, cancelar volta ao lobby sem matchId/ponto, trocar de robô na
  preparação desmarca o pronto (no lobby normal mantém), convidado que cai
  espera reconexão e só cancela no fim se ficar <2 conectados, cliente entra
  na preparação pelo `LOBBY`/`STATE` periódico com relógio sincronizado e
  vê quem já aceitou, `SET` velho fora de ordem ignorado, cancelamento chega
  ao cliente, pontuação não duplica, regressão de 60 partidas IA × IA com
  campeão. Strings novas conferidas no dex (ACEITAR E ENTRAR, PREPARAÇÃO).
- **Testes em celulares** — na v1.4, a descoberta e o lobby funcionaram,
  mas o convidado ficou preso no lobby ao iniciar a partida. Na v1.5, dois
  jogadores concluíram uma partida LAN por 2 a 1 e o campeão recebeu o ponto.
  A preparação de 15 s da v1.6 ainda precisa de validação em aparelhos reais.

## iPhone

O [guia do protótipo iOS](ios/README.md) descreve a verificação local,
a compilação manual no GitHub Actions e a conexão por IP.

