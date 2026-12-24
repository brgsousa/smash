# S.M.A.S.H. 2.0 para iPhone

O protótipo nativo traduz com J2ObjC as mesmas classes Game, Net, Score,
Nickname e MainActivity do Android e do PC. O UIKit controla a janela,
a área segura e o multitoque. O Core Graphics desenha os elementos da
arena e o AVFoundation reproduz os arquivos WAV originais.

Na raiz do projeto, execute `bash ios/build.sh --check` com JDK 11 ou 17
para verificar os fontes Java e testar o traçado do Tesla e dos espinhos.
Esse teste não compila o código Objective-C.

Para gerar o pacote, abra **Actions → iOS → Run workflow** na branch
`main` do repositório privado. A execução é manual, limitada a 30 minutos.
O artefato SMASH-iPhone expira em três dias. Extraia o ZIP para obter
o arquivo `smash-v2.0.ipa` sem assinatura. A instalação exige assinatura pessoal. Não envie
credenciais, certificados nem perfis de provisionamento ao repositório.

Para a primeira partida em rede, crie a sala no Android ou Windows com
a mesma versão. No iPhone, escolha procurar partidas, informe o IPv4 do
anfitrião e permita o acesso à rede local. A entrada direta dispensa a
descoberta por broadcast. Valide primeiro o treino e depois a LAN.
