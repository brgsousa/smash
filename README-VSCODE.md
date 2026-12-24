# S.M.A.S.H. no VS Code — como importar e continuar daqui

Este pacote é o projeto completo do jogo (v2.2), já organizado para abrir
no VS Code e continuar o desenvolvimento de lá, inclusive com o Codex.

## 1. Abrir o projeto no Linux

No VS Code, use **Arquivo → Abrir Pasta** e selecione a raiz do projeto,
por exemplo `~/desenvolvimento/smash`. As extensões recomendadas estão em
`.vscode/extensions.json`.

## 2. Pré-requisitos

- Bash, JDK 17 ou superior e `zip`.
- Android SDK com Build Tools 34.0.0 e plataforma Android 34.

O script procura o SDK em `ANDROID_HOME`, depois em `ANDROID_SDK_ROOT`.
Se nenhuma variável estiver definida, procura em `~/Android/Sdk` e
`~/android-sdk`.

## 3. Gerar o APK

Pressione **Ctrl+Shift+B** para executar a tarefa **Gerar APK (build manual)**.
No terminal, o comando equivalente é `bash ./build-manual.sh`.

O arquivo `smash-v2.2.apk` fica na raiz do projeto. Para atualizar o jogo
mantendo o nickname e a pontuação, use a chave oficial do Smash 2.0.
Configure `SMASH_KEYSTORE` ou salve a keystore privada em
`$HOME/chaves/smash-signing-key.p12`. O script verifica a identidade do
certificado e se recusa a gerar um APK oficial com chave diferente.
Também é possível acionar manualmente **Actions → Android - APK assinado**
para gerar o APK com a mesma chave guardada em Secrets do repositório.

Para gerar a versão de PC no Linux, abra **Tarefas → Executar Tarefa** e
selecione **Gerar ZIP portátil para Windows x64**. Veja os pré-requisitos no
[README](README.md#gerar-o-pacote-windows-no-linux).

## 4. Continuar com o Codex
- Abra a extensão do Codex no VS Code, entre com sua conta ChatGPT Plus
  e peça as alterações em português mesmo.
- O arquivo **`AGENTS.md`** na raiz já traz o contexto do projeto para o
  agente: estrutura, regras do jogo que não podem quebrar, acentuação,
  como subir a versão. O Codex lê esse arquivo automaticamente.
- O **`README.md`** tem o histórico completo das versões 1.0 a 2.2.

## 5. Ao lançar uma versão nova
Atualize `versionCode` e `versionName` em `app/build.gradle` e os valores
correspondentes em `Game.java`. O script deriva o nome do APK e verifica se as versões coincidem.
Todos os celulares precisam usar a mesma versão para jogar em rede.
