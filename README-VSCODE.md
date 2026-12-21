# S.M.A.S.H. no VS Code — como importar e continuar daqui

Este pacote é o projeto completo do jogo (v1.6), já organizado para abrir
no VS Code e continuar o desenvolvimento de lá, inclusive com o Codex.

## 1. Importar
1. Descompacte o zip numa pasta sua (ex.: `Documentos\smash`).
2. No VS Code: **Arquivo → Abrir Pasta** e escolha a pasta `smash-vscode`
   (a que contém este arquivo). Não é "importar projeto": é só abrir a pasta.
3. O VS Code vai sugerir as extensões recomendadas do projeto — aceite:
   **Codex** (OpenAI), **Extension Pack for Java** e **Gradle for Java**.

## 2. Pré-requisitos para gerar o APK
- **JDK 17 ou mais novo** instalado.
- **Android SDK** com build-tools 34.0.0 e platform android-34.
  O jeito mais fácil de ter isso é instalar o Android Studio uma vez e
  baixar esses itens no SDK Manager dele; depois você nem precisa abrir
  o Android Studio, o VS Code usa o SDK instalado.
  No Windows o caminho padrão é `%LOCALAPPDATA%\Android\Sdk`
  (ou defina a variável `ANDROID_HOME`).

## 3. Gerar o APK
- No VS Code: **Ctrl+Shift+B** → tarefa "Gerar APK (build manual)".
  No Windows roda `build.ps1`; no Linux/macOS, `build-manual.sh`.
- Sai `smash.apk` (e `smash-v1.6.apk`) na raiz da pasta, assinado com a
  chave debug. É só copiar pro celular e instalar por cima da versão
  atual — nickname e pontuação são mantidos.
- Alternativa: o projeto também é um projeto Gradle padrão
  (`app/build.gradle`), então abre no Android Studio e na extensão
  Gradle do VS Code, se preferir esse caminho.

## 4. Continuar com o Codex
- Abra a extensão do Codex no VS Code, entre com sua conta ChatGPT Plus
  e peça as alterações em português mesmo.
- O arquivo **`AGENTS.md`** na raiz já traz o contexto do projeto para o
  agente: estrutura, regras do jogo que não podem quebrar, acentuação,
  como subir a versão. O Codex lê esse arquivo automaticamente.
- O **`README.md`** tem o histórico completo das versões 1.0 a 1.6.

## 5. Ao lançar uma versão nova
Suba `versionCode` e `versionName` em três lugares, sempre juntos:
`app/build.gradle`, `build.ps1` e `build-manual.sh`.
Lembre que no multiplayer **todos os celulares precisam estar na mesma
versão** para jogar juntos.
