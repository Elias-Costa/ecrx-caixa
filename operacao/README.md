# Operação

Tudo o que põe o sistema no ar e o mantém de pé: a imagem, o CI que publica e faz o deploy, a VPS e
o preparo dela, a cópia cifrada de hora em hora, a restauração, a recriação da máquina, os registros
de acesso guardados por 6 meses, o incidente de segurança, os pedidos sobre dados pessoais, a carga de correção e o ensaio local de tudo isso.

Nenhum dado pessoal sai do Brasil, nem na cópia cifrada, com uma exceção: as mensagens do administrador
e de quem conhece o sistema pelo WhatsApp do atendimento, que o aviso de privacidade informa. Dado de
Cliente ou de funcionário não passa por ele: os pedidos sobre dados pessoais e o encerramento vão ao
e-mail de atendimento, num provedor no Brasil. A aplicação, o PostgreSQL 17 e a cópia rodam
em contêineres numa VPS no Brasil, e a cópia vai para um bucket do S3 da AWS na região dela no Brasil
(`sa-east-1`), outro fornecedor. As imagens são construídas no GitHub Actions e publicadas no registro
de contêineres do GitHub: levam o código deste repositório, nenhum dado. O vigia recebe só um sinal
sem corpo.

| Arquivo | O que é |
|---|---|
| [`Dockerfile`](../Dockerfile) | Imagem do jar único, com a API e o aplicativo na mesma origem |
| [`.dockerignore`](../.dockerignore) e [`.dockerignore`](.dockerignore) desta pasta | O que cada build de imagem enxerga: só o que compila o jar, e só os scripts que a imagem da cópia copia |
| [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) | Testes Java e do front-end, build, lint e avisos de segurança das dependências a cada push no `main` e a cada pull request, e os avisos também uma vez por semana; no push verde, a publicação das imagens; pelo botão, o deploy de urgência |
| [`.github/dependabot.yml`](../.github/dependabot.yml) | Uma vez por mês, um pull request com as versões novas das Actions do CI e das imagens de terceiros, que ficam [presas](#dependências-presas) pelo SHA do commit e pelo digest |
| [`vps/`](vps/) | A VPS: o compose da produção, o proxy, o banco com o papel da aplicação sem superusuário, o preparo da máquina, o limite de conexões por origem, a configuração, o deploy e o deploy da madrugada, a cópia agendada, o vigia, os alertas de recusas e de erros, a consulta dos registros de acesso, a regra do auditd e as tarefas do systemd |
| [`dependencias/`](dependencias/) | A verificação dos avisos de segurança das dependências e das imagens, e as exceções fundamentadas a ela |
| [`copia/`](copia/) | Imagem da cópia, a cópia, a restauração e a conferência entre as duas |
| [`exclusao/`](exclusao/) | O encerramento de uma Conta a pedido |
| [`acessos/`](acessos/) | O fechamento diário dos registros de acesso e a leitura deles numa consulta, na imagem da cópia |
| [`carga/carga.mjs`](carga/carga.mjs) | Carga de correção contra uma instalação |
| [`plano/codigo.mjs`](plano/codigo.mjs) | O código de ativação de um pedido de plano, gerado depois do Pix conferido |
| [`publicacao/conferir-identificacao.mjs`](publicacao/conferir-identificacao.mjs) | A conferência, no CI, de que a empresa e os canais de atendimento que o aplicativo mostra estão preenchidos |
| [`ensaio/compose.yaml`](ensaio/compose.yaml) | A produção em miniatura, na máquina local, por cima do compose da VPS |

## Do push à produção

1. O push no `main` dispara o CI, com dois jobs em paralelo. Um roda `sh mvnw -B -ntp verify`, que
   roda os testes Java contra um PostgreSQL em contêiner, os testes e o build do front-end e gera o
   jar, e depois o lint do front-end e a conferência da
   [identificação da empresa](#identificação-da-empresa-e-canais-de-atendimento), que reprova o commit
   com algum campo em branco. O outro constrói as duas imagens do commit e confere os avisos
   de segurança das dependências delas, das imagens do proxy e do banco e do front-end (ver
   [Avisos de segurança das dependências](#avisos-de-segurança-das-dependências)).
2. Com os dois jobs verdes, e com a variável do repositório `PUBLICAR_NA_VPS` valendo `true`, o job
   `publicar` constrói as duas imagens do commit e as publica no registro de contêineres do GitHub,
   em `ghcr.io/elias-costa/ecrx-caixa` e `ghcr.io/elias-costa/ecrx-caixa-copia`, com o SHA como
   tag, pelo token da própria execução. Nada vai ao ar aqui. Sem a variável, o CI testa e não publica.
3. Toda madrugada, às 3h UTC (0h no fuso America/Bahia, o começo da janela de manutenção), o timer
   `ecrx-caixa-implantar` da VPS roda o [deploy da madrugada](vps/implantar-agendado.sh): ele
   pergunta à API pública do GitHub o último commit do `main` cuja execução de push passou inteira e
   o entrega ao script de deploy; se ele já está no ar, nada acontece. Para uma correção urgente, o
   botão **Run workflow** do CI, na aba Actions, faz a mesma pergunta e pede o mesmo deploy à VPS,
   por SSH, na hora.
4. Na VPS, o [script de deploy](vps/implantar.sh) confere o pedido, põe o clone do repositório no
   commit, baixa as imagens dele, em até três tentativas com 30 segundos entre elas, e troca a
   aplicação: a antiga para, e a nova aplica as migrations, valida o schema contra as entidades e
   passa no healthcheck. Enquanto isso, o proxy segura as requisições. A versão no ar só é gravada
   depois de a nova ficar saudável. Se as imagens não baixam, se a nova não fica saudável em 5
   minutos ou se o proxy recusa o `Caddyfile` novo, o deploy devolve o clone à versão no ar e falha:
   o da madrugada manda o sinal de falha ao [vigia](#vigia), que avisa por e-mail, e o do botão deixa
   o CI vermelho, e o GitHub avisa.

**Por que um timer na VPS, e não a agenda do CI.** A agenda do GitHub atrasa com carga: o cron das 3h
UTC disparou entre 7h40 e 10h50 UTC todos os dias de um mês inteiro, depois do fim da janela. O
relógio da máquina não atrasa, já agenda a cópia e as atualizações, e o repositório público dispensa
token para a pergunta. O resultado do deploy da madrugada fica no journald
(`journalctl -u ecrx-caixa-implantar`), não na aba Actions.

A chave SSH do CI, o único segredo do repositório, só roda esse script, e o script só aceita um commit
que já está no `main`: o GitHub entrega pelo SHA também commits de forks, e quem tivesse a chave
poderia pedir um deles. O timer não usa a chave: o script dele, como o de deploy, é cópia fora do
repositório, feita pelo preparo, para um commit não trocar as regras do próprio deploy.

**Por que de madrugada.** As duas versões da aplicação não cabem juntas na memória da VPS, então a
troca para a aplicação por uns 40 segundos. O proxy segura cada requisição nova até a nova versão
aceitar a conexão, mas uma requisição já em andamento quando a antiga fecha a conexão volta com erro,
e o aplicativo não trata esse erro como falta de rede. No ensaio local, com a carga rodando durante
uma troca, duas de 1.362 requisições voltaram assim. De madrugada ninguém fica exposto a isso sem
querer; pelo botão, quem aperta aceita.

**Migration, compose e banco só na janela.** O script recusa entre 8h e 3h UTC o commit cuja diferença
para a versão no ar toca `src/main/resources/db/migration/`, o [`compose.yaml`](vps/compose.yaml) ou a
[imagem do banco](vps/banco/Dockerfile): a migration altera o schema com a aplicação parada, e os
outros dois podem recriar o banco ou o proxy. O botão não passa por cima disso; a execução da
madrugada leva o commit na noite seguinte. A mesma janela, das 0h às 5h no fuso America/Bahia (3h às
8h UTC), vale para troca de plano da VPS, restauração e qualquer manutenção que possa derrubar o
serviço.

**A falha no meio do deploy.** O proxy lê o `Caddyfile` e as autoridades do webhook de cada PSP
direto do clone, e a cópia e os vigias rodam o compose e os scripts dele. Parado no commit novo depois
de uma falha, o clone ficaria à frente dos contêineres: um reinício do proxy leria o `Caddyfile` novo
com a definição antiga do contêiner, e um site que dependa de variável ou montagem nova não deixaria
o proxy subir, levando o aplicativo junto. Por isso o script devolve o clone à versão gravada em
`versao.env` antes de recusar, e a recusa diz para onde ele voltou. Os contêineres que a troca já
recriou ficam como estão. O commit continua sendo o último aprovado, e a madrugada seguinte, ou o
botão, tenta de novo.

**A noite perdida.** Com a máquina desligada às 3h UTC, ou com a API do GitHub fora do ar, o deploy
daquela noite não acontece, e o check `deploy` do vigia avisa; o commit continua sendo o último
aprovado e vai na noite seguinte, ou pelo botão. A agenda do GitHub ficou só com a verificação
semanal das dependências, que pode atrasar sem dano; ela para depois de 60 dias sem atividade num
repositório público, e é religada na aba Actions.

**Voltar atrás.** O caminho é reverter o commit no `main`: o push verde publica as imagens, e a
madrugada ou o botão põe no ar. Na VPS, como root, `/usr/local/sbin/ecrx-caixa-implantar <SHA>`
põe no ar um commit anterior do `main` na hora, mas a execução da madrugada volta ao último aprovado.

## Imagem

Três estágios: o build, com o Maven e o Node que o `pom.xml` fixa, em imagem com glibc; a extração
do jar em camadas, das que mudam menos para as que mudam mais; e a execução, só com o JRE e sem root,
com o usuário `caixa` de uid e gid 10001, fixos para o servidor dar a ele, e só a ele, a leitura dos
certificados Pix montados. Os testes do front-end rodam no build da imagem, porque fazem parte do
empacotamento. Os testes Java não, porque sobem um PostgreSQL em contêiner e o build não tem Docker;
quem os garante é o CI, antes da publicação. O rótulo `org.opencontainers.image.source` liga as duas
imagens a este repositório no registro, e é por ele que o deploy acha as versões antigas para apagar.
As imagens base ficam [presas por digest](#dependências-presas). O estágio de build instala o `unzip`:
sem ele, o wrapper do Maven baixaria o pacote `.tar.gz` no lugar do `.zip`, que tem outro checksum, e
recusaria a distribuição.

O build enxerga só o que o [`.dockerignore`](../.dockerignore) da raiz deixa passar: o wrapper do
Maven, o `pom.xml`, `src/main/` e `frontend/`, sem os gerados do front-end e sem configuração local,
chave, certificado ou registro de execução que alguém deixe nessas pastas. Um arquivo desses em
`src/main/resources` entraria no jar, e em `frontend/public` seria servido pela aplicação a quem o
pedisse. Os padrões começam com `**/` porque, no `.dockerignore`, um padrão sem barra só vale na raiz.
A imagem da cópia tem contexto próprio, esta pasta, e um [`.dockerignore`](.dockerignore) próprio,
que deixa entrar só os scripts e as consultas que ela copia: o ambiente do ensaio, uma chave ou o
resultado de uma carga deixados aqui não chegam ao build.

A JVM foi medida sob a carga de correção com meia CPU, no limite de 512 MB e no de 1 GB:
`-XX:+UseSerialGC -XX:MaxRAMPercentage=45 -XX:+ExitOnOutOfMemoryError`, pelo `JAVA_TOOL_OPTIONS` da
imagem. O porquê de cada valor está no próprio `Dockerfile`. Um `JAVA_TOOL_OPTIONS` definido no compose
substitui o da imagem inteiro: repita os três valores e meça de novo com a carga.

## Avisos de segurança das dependências

O CI confere os avisos de segurança publicados para o que vai ao ar: as bibliotecas Java dentro da
imagem da aplicação, os pacotes das duas imagens, as imagens do proxy e do banco que rodam na VPS e o
`package-lock.json` do front-end, inclusive as dependências de build, que geram o pacote e o service
worker servidos. A ferramenta é o Trivy, pela imagem oficial presa por digest em
[`dependencias/verificar.sh`](dependencias/verificar.sh), que constrói as imagens do checkout e as
examina. O proxy é o do digest preso no [`compose.yaml`](vps/compose.yaml) da VPS, e o banco é
construído do mesmo [Dockerfile](vps/banco/Dockerfile) que a VPS constrói: trocar o digest lá troca o
que se confere aqui. Roda a cada push no `main`, a cada pull request e uma vez por semana, num job sem
segredo nenhum. O mesmo script roda na máquina, com o Docker de pé, inclusive no Git Bash do Windows:

```bash
sh operacao/dependencias/verificar.sh
```

As bases de avisos ficam no volume `ecrx-caixa-trivy`. As imagens base estão presas por digest,
então a verificação examina a mesma base que a publicação constrói e que está no ar, e a execução
semanal confere a base em produção.

**O que barra a publicação:** aviso alto ou crítico que já tenha versão corrigida. Antes do portão,
cada alvo tem o relatório completo no log, com as severidades menores e os avisos ainda sem correção,
que não barram. O job `publicar` só roda com a verificação verde. A execução semanal confere o
`main` sem publicar, para um aviso novo numa dependência que não mudou aparecer sem esperar o próximo
push; a falha dela é avisada pelo GitHub a quem mexeu por último na agenda do workflow.

**Exceção fundamentada:** um aviso que barra, mas não alcança o que é publicado, ou cuja correção
ainda não pode entrar, vai para [`dependencias/excecoes.yaml`](dependencias/excecoes.yaml) com o
pacote, o porquê e a data de revisão, no máximo 90 dias à frente. Vencida a data, o aviso volta a
barrar até alguém revisar. A justificativa é pública. O purl do pacote sai no relatório da ferramenta
com `--format json`.

**Ajustes que a verificação sustenta:**

- O `pom.xml` fixa versões do Tomcat e do Jackson mais novas que as gerenciadas pelo Spring Boot, e as
  duas linhas saem quando ele gerenciar versões iguais ou mais novas.
- As imagens da cópia e do banco apagam o `gosu` que a imagem base traz. A da cópia não usa o ponto
  de entrada da base, e a do banco começa já como o usuário `postgres`, então o ponto de entrada nunca
  chama o `gosu`.
- A imagem da aplicação tira o GnuPG que a imagem base traz, e com ele as bibliotecas que só ele usava,
  como a SQLite. Nada nela chama o GnuPG. O comando roda sem rede e só tira pacotes; com uma base nova que
  venha sem o GnuPG, o build para nele, e a linha sai do [`Dockerfile`](../Dockerfile) na mesma troca.

**O que fica de fora:** as dependências de teste do Java e os plugins do Maven, que não vão para a
imagem; os binários do PostgreSQL das imagens do banco e da cópia, compilados na base, sem registro de
pacote para a ferramenta conferir; e o Java das bases da Temurin, instalado fora do gerenciador de
pacotes: a ferramenta vê os pacotes do Alpine e não o JDK. A correção desses dois chega pela troca do
digest da base, que o Dependabot propõe. Trocar a versão da ferramenta é trocar o digest no script,
conferido em mais de um registro.

## Dependências presas

O que entra nas imagens ou roda no CI fica preso a uma versão que não pode ser trocada por baixo dela:

| O quê | Preso por | A troca |
|---|---|---|
| Actions do [CI](../.github/workflows/ci.yml) | SHA do commit, com a versão no comentário | Dependabot, uma vez por mês |
| Bases da imagem da aplicação, da cópia e do banco | Digest, nos três Dockerfiles; a cópia e o banco com o mesmo | Dependabot, uma vez por mês |
| Proxy da VPS | Digest, no [`compose.yaml`](vps/compose.yaml) | Dependabot, uma vez por mês |
| Maven | SHA-256 do zip, em `distributionSha256Sum` no [`maven-wrapper.properties`](../.mvn/wrapper/maven-wrapper.properties) | À mão |
| Trivy | Digest, no [`verificar.sh`](dependencias/verificar.sh) | À mão |
| Pacotes do front-end | `package-lock.json`, instalado com `npm ci` | À mão |

**O pull request do Dependabot.** Uma vez por mês, um por grupo: as Actions; as bases dos três
Dockerfiles; e o proxy. Só entra versão publicada há ao menos 7 dias, e, nas imagens, nunca versão
maior: outro Java ou outro PostgreSQL é decisão, e o PostgreSQL novo pede a migração dos dados. O CI
inteiro roda sobre o pull request, a verificação de avisos inclusive; verde, incorpore. A base do banco
e o proxy mudam a pasta do banco e o compose, e o deploy os leva só na janela. Uma imagem nova pede
conferir as [exceções](dependencias/excecoes.yaml) que ela corrige, que o pull request não tira
sozinho, e dar o purl novo às que continuam.

**Trocar o Maven** é trocar a URL e o `distributionSha256Sum` juntos, com o SHA-256 do zip, conferido
pelo SHA-512 que a Apache publica. Com a URL nova e o checksum antigo, o wrapper recusa a distribuição.
Ele confere o arquivo ao baixar: numa máquina nova, no build da imagem e no CI; a distribuição já
extraída numa máquina não é conferida de novo.

**As imagens deste repositório vão ao ar pelo tag do SHA**, que o registro deixa reescrever. Só o
reescreve um workflow deste repositório com permissão de publicar pacotes, que é o job `publicar`, com
as Actions presas, ou uma credencial da conta. Por isso a conta não guarda token clássico com
`write:packages`. Quem tem acesso de escrita ao repositório já poderia pôr no `main` um commit que passa
no CI, e o digest no deploy não mudaria isso; contra o roubo da conta vale a verificação em duas etapas
da [primeira publicação](#primeira-publicação).

## A VPS

Uma máquina só, com AlmaLinux 9, 1 vCPU e 2 GB, e tudo em contêineres pelo
[`compose.yaml`](vps/compose.yaml):

| Serviço | O que é | Memória |
|---|---|---|
| `proxy` | Caddy, preso por digest: termina o HTTPS, com o certificado obtido e renovado por ele, e encaminha à aplicação. O único com porta publicada, a 80 e a 443 | 128 MB |
| `app` | A aplicação, da imagem do commit no ar, sem porta publicada | 1 GB |
| `banco` | PostgreSQL 17, da imagem construída de [`vps/banco/`](vps/banco/Dockerfile), sem porta publicada, com os dados num volume | 512 MB |
| `seed` | Perfil `seed`: cria uma Conta e termina | 1 GB |
| `redefinir-senha` | Perfil `redefinir-senha`: dá ao administrador uma senha provisória, derruba os aparelhos de todos os usuários da Conta e termina | 1 GB |
| `suspender-conta` | Perfil `suspender-conta`: suspende na hora o acesso de uma Conta, derruba os aparelhos de todos os usuários dela e termina | 1 GB |
| `reativar-conta` | Perfil `reativar-conta`: devolve o acesso à Conta suspensa e termina | 1 GB |
| `copia` | Perfil `copia`: a cópia cifrada, pelo timer de hora em hora | 256 MB |
| `acessos` | Perfil `acessos`: fecha os dias dos [registros de acesso](#registros-de-acesso), pelo timer diário, e lê os dias pedidos numa consulta por ordem judicial; sem rede | 128 MB |
| `restaurar` | Perfil `restauracao`: restaura uma cópia num banco vazio, por padrão o desta máquina | |
| `encerrar` | Perfil `exclusao`: encerra uma Conta a pedido | |

Nenhum contêiner usa swap, nos limites em que a memória foi medida: a JVM com o heap em disco
travaria. Somados, os limites e o sistema passam um pouco de 2 GB, e o swap de 1 GB da máquina socorre
o sistema e o Docker num pico. A CPU não tem limite por serviço. O Docker abre a porta publicada por
fora do firewall da máquina, e por isso só o proxy publica alguma, e só em IPv4, onde o
[limite de conexões por origem](#borda) a alcança.

Na máquina, fora dos contêineres:

| Caminho ou unidade | O que é |
|---|---|
| `/opt/ecrx-caixa/repositorio` | Clone deste repositório público, no commit no ar; é dele que saem o compose e os scripts |
| `/etc/ecrx-caixa/ecrx-caixa.env` | A [configuração](#configuração), só do root |
| `/etc/ecrx-caixa/efi.env` e `efi/` | As credenciais e os certificados Pix de cada Conta |
| `/var/lib/ecrx-caixa/versao.env` | O commit no ar, gravado pelo deploy |
| `/var/log/ecrx-caixa/acessos` | Os [registros de acesso](#registros-de-acesso), 6 meses, só do usuário da aplicação; vazia enquanto a guarda está desligada |
| `/var/log/ecrx-caixa/inventario-dos-acessos.log` | O inventário de cada consulta aos registros de acesso, só do root, por 5 anos |
| `/etc/audit/rules.d/ecrx-caixa-acessos.rules` | A regra do auditd que registra quem lê a pasta dos registros de acesso, cópia de [`vps/auditd/`](vps/auditd/ecrx-caixa-acessos.rules) feita pelo preparo |
| `/usr/local/sbin/ecrx-caixa-implantar` | O script de deploy, cópia de [`vps/implantar.sh`](vps/implantar.sh) feita pelo preparo, fora do repositório, para um commit não trocar as regras do próprio deploy |
| `/usr/local/sbin/ecrx-caixa-implantar-agendado` | O deploy da madrugada, que pergunta ao GitHub o último commit aprovado e chama o script de deploy; cópia de [`vps/implantar-agendado.sh`](vps/implantar-agendado.sh), fora do repositório pelo mesmo motivo |
| `/etc/nftables/ecrx-caixa-limite.nft` | O [limite de conexões por origem](#borda), cópia de [`vps/limite-de-conexoes.nft`](vps/limite-de-conexoes.nft) feita pelo preparo, fora do repositório, pelo mesmo motivo |
| `ecrx-caixa-limite.service` | Carrega esse limite a cada boot, depois do firewalld e antes do Docker |
| `ecrx-caixa-implantar.timer` | O [deploy da madrugada](#do-push-à-produção), às 3h UTC |
| `ecrx-caixa-copia.timer` | A [cópia](#cópia-de-hora-em-hora-cifrada), toda hora cheia, em UTC |
| `ecrx-caixa-vigia.timer` | O sinal de vida para o [vigia](#vigia), a cada 5 minutos |
| `ecrx-caixa-recusas.timer` | O [alerta de recusas](#vigia), a cada 5 minutos |
| `ecrx-caixa-erros.timer` | O [alerta de erros](#vigia), a cada 5 minutos |
| `ecrx-caixa-acessos.timer` | O fechamento dos [registros de acesso](#registros-de-acesso), às 00:30 UTC |
| `dnf-automatic.timer` | As atualizações de segurança, às 7h30 UTC, dentro da janela, com reinício quando pedido |

O [preparo](vps/preparar.sh) deixa o SSH só por chave e sem root, o firewall só com o SSH, nas portas
em que o `sshd` já escuta (a 22022, na VPS da HostGator), HTTP e HTTPS,
o limite de conexões simultâneas por origem às portas do proxy, o fuso em UTC, o swap de 1 GB, e os
logs do sistema e dos contêineres no journald, um arquivo por dia, apagados depois de 7 dias, com teto
de 1 GB: os logs podem levar o endereço de quem acessa. Deixa também a pasta dos
[registros de acesso](#registros-de-acesso), fora do journald, e o auditd registrando quem a lê. O usuário
`implantacao` existe só para o CI: a chave dele, com `restrict` e um comando forçado, só roda o script
de deploy, e o sudo só lhe deixa rodar esse script, sem argumento, recebendo o SHA pelo ambiente.

A VPS da HostGator vem com o fail2ban ligado, e o preparo o mantém: falhas seguidas de login no SSH a
partir de uma origem a bloqueiam por alguns minutos, e no primeiro bloqueio visto todas as portas da
máquina pararam de responder, não só a do SSH. O `ssh` tenta senha sozinho quando a chave não é aceita,
então nenhuma prova de SSH se faz contra a VPS, e o administrador só entra com a chave já instalada.
Para tirar uma origem do bloqueio, como root: `fail2ban-client set sshd unbanip <IP>`.

**Na VPS, os comandos são como root** (`sudo -i`). Todo comando do compose passa por
[`compose.sh`](vps/compose.sh), que acrescenta a configuração e a versão no ar:

```bash
cd /opt/ecrx-caixa/repositorio/operacao/vps
sh compose.sh ps
journalctl CONTAINER_NAME=ecrx-caixa-app-1 --since -1h
journalctl CONTAINER_NAME=ecrx-caixa-app-1 --since -1h | grep evento=
```

Os eventos de segurança da aplicação saem uma linha cada, começando por `evento=`: o login certo e o
recusado, o bloqueio do login, o token recusado, o acesso recusado por perfil ou pela senha provisória
(`motivo=senha_provisoria`), o aviso Pix recusado, a
troca e a redefinição de senha, a saída de todos os aparelhos e as ações do administrador sobre
usuários, plano, configuração e Cliente. Cada linha leva o IP de origem, os ids de Conta, de Usuário e
do alvo e o motivo da recusa numa palavra fixa, nunca nome, e-mail, contato, senha ou token; a recusa
de uma Conta suspensa leva o motivo `conta_suspensa`. A [suspensão](#suspensão-de-uma-conta) e o
reverso saem da execução avulsa, como `conta.suspensa` e `conta.reativada`, sem origem. O erro
inesperado sai com o método, o caminho e a pilha, sem as mensagens das exceções.

Rodar o preparo de novo refaz cada passo sem duplicar nada. Mudou o `implantar.sh`, o
`implantar-agendado.sh` ou o `limite-de-conexoes.nft`, rode-o de novo: é ele que copia os três para
fora do repositório e recarrega o limite.

## Configuração

O arquivo `/etc/ecrx-caixa/ecrx-caixa.env` é gerado uma vez por
[`criar-configuracao.sh`](vps/criar-configuracao.sh), que o preparo chama: os segredos que nascem na
máquina saem aleatórios, e o resto fica vazio, para preencher à mão. Ele nunca sobrescreve um arquivo
que já existe. Valores sem aspas e sem espaço em volta do sinal de igual. Cada contêiner recebe só as
variáveis que o compose lista para ele.

| Variável | De onde vem | Para quê |
|---|---|---|
| `ECRX_CAIXA_DOMINIO` | O domínio, com o registro A para a VPS | O site do proxy, o certificado e a conferência do vigia |
| `ECRX_CAIXA_WEBHOOK_DOMINIO` | Um subdomínio só do aviso Pix da Efí, também com o registro A para a VPS | O site do proxy que exige o certificado de cliente da Efí, e a URL que o cadastro do webhook da Efí registra; ver [Webhook Pix](#webhook-pix). Vazio, o site fica num nome que só a máquina resolve |
| `ECRX_CAIXA_WEBHOOK_DOMINIO_INTER` | Um subdomínio só do aviso Pix do Inter, também com o registro A para a VPS | O site do proxy que exige o certificado de cliente do Inter, e a URL que o cadastro do webhook do Inter registra; ver [Webhook Pix](#webhook-pix). Vazio, o site fica num nome que só a máquina resolve |
| `ECRX_CAIXA_DB_PASSWORD` | Gerada | A senha do papel `ecrx_caixa`, sem superusuário, para a aplicação, a cópia, a restauração e o encerramento; o banco a lê só no primeiro `initdb`, para criar o papel. Trocá-la depois exige trocá-la também dentro do banco; ver [Banco](#banco) |
| `ECRX_CAIXA_DB_SUPERUSUARIO_PASSWORD` | Gerada | A senha do superusuário `postgres`, que só o contêiner do banco recebe, no primeiro `initdb`. Nenhum serviço conecta com ela |
| `ECRX_CAIXA_JWT_SECRET` | Gerada | Assinatura dos tokens, com ao menos 32 bytes. Trocá-la obriga todo mundo a entrar de novo |
| `ECRX_CAIXA_PLANO_SECRET` | Gerado; guarde também fora da máquina | Confere o código de ativação de cada pedido de plano; ver [Pedido de plano](#pedido-de-plano-e-código-de-ativação). A aplicação não sobe sem ele |
| `ECRX_CAIXA_MENSALIDADE_COMPLETO` | À mão, em reais, com ponto decimal | A mensalidade do plano, o valor de cada pedido. A aplicação não sobe sem ela |
| `ECRX_CAIXA_REMOCOES_BUCKET` e `ECRX_CAIXA_REMOCOES_AWS_*` | O bucket de remoções e a credencial que só grava nele | O registro mínimo antes de uma exclusão; ver [Remoção](#remoção-de-dados-e-encerramento-da-conta) |
| `ECRX_CAIXA_REMOCOES_DESTINO` | `s3:<bucket de remoções>/remocoes` | O encerramento grava ali, e a restauração lê dali |
| `ECRX_CAIXA_RESUMO_REMETENTE` | `resumo@caixa.ecrxtecnologia.com.br`, depois de a identidade estar verificada no SES | O remetente dos dois resumos por e-mail; ver [Resumo do caixa por e-mail](#resumo-do-caixa-por-e-mail) e [Resumo da semana por e-mail](#resumo-da-semana-por-e-mail). Vazio, os dois ficam desligados |
| `ECRX_CAIXA_COPIA_CHAVE_PUBLICA` | A linha `age1...` da chave pública | A cópia é cifrada para ela |
| `ECRX_CAIXA_COPIA_DESTINO` e `ECRX_CAIXA_COPIA_DESTINO_DIARIA` | `s3:<bucket>/horaria` e `s3:<bucket>/diaria` | Os dois destinos da cópia |
| `ECRX_CAIXA_COPIA_HORA_DIARIA` | `6` | A hora UTC da cópia que fica 30 dias |
| `ECRX_CAIXA_COPIA_AWS_*` | A credencial do usuário do IAM da cópia | Grava objeto novo no bucket, e mais nada |
| `ECRX_CAIXA_VIGIA_COPIA`, `ECRX_CAIXA_VIGIA_MAQUINA`, `ECRX_CAIXA_VIGIA_RECUSAS`, `ECRX_CAIXA_VIGIA_ERROS` e `ECRX_CAIXA_VIGIA_DEPLOY` | Os endereços de sinal dos cinco checks | O [vigia](#vigia) |

`/etc/ecrx-caixa/efi.env` guarda, para cada Conta que recebe pelo Pix integrado, com o UUID da
Conta em maiúsculas e sem hífens, `ECRX_CAIXA_EFI_<UUID>_AMBIENTE`, `_CLIENT_ID`, `_CLIENT_SECRET`,
`_CHAVE_PIX`, `_CERTIFICADO_P12`, `_CERTIFICADO_SENHA`, `_WEBHOOK_ID` e `_WEBHOOK_SECRET`. Os dois
do webhook vão na URL que a Efí chama: só letras, números, hífen e sublinhado, um par por Conta, como
os de `openssl rand -hex 16` e `openssl rand -hex 32`. O
certificado `.p12` vai em `/etc/ecrx-caixa/efi/<uuid da Conta>.p12`, com dono 10001, e
`_CERTIFICADO_P12` aponta para `/segredos/efi/<uuid da Conta>.p12`, onde a pasta aparece dentro da
aplicação, só para leitura.

`/etc/ecrx-caixa/inter.env` guarda o mesmo para cada Conta que recebe pelo Inter:
`ECRX_CAIXA_INTER_<UUID>_AMBIENTE` (`HOMOLOGACAO`, o ambiente de testes do Inter, ou `PRODUCAO`),
`_CLIENT_ID`, `_CLIENT_SECRET`, `_CHAVE_PIX`, `_CERTIFICADO_CRT`, `_CERTIFICADO_KEY`,
`_CONTA_CORRENTE`, só quando a integração tem mais de uma conta, `_WEBHOOK_ID` e `_WEBHOOK_SECRET`,
com o par do webhook escolhido como o da Efí. O certificado e a chave vão como o Inter os entrega, em
`/etc/ecrx-caixa/inter/<uuid da Conta>.crt` e `.key`, com dono 10001, e as duas variáveis apontam
para `/segredos/inter/<uuid da Conta>.crt` e `.key`. A chave precisa estar em PKCS8, com a linha
`BEGIN PRIVATE KEY`, que é como o Inter a entrega. O arquivo e a pasta do Inter são opcionais para o
compose, que por isso pede o Docker Compose 2.24 ou mais (`docker compose version`): a máquina
preparada antes deles sobe sem eles, e o `preparar.sh` os cria vazios ao rodar de novo.

Na conta Inter Empresas, a integração sai de Soluções para sua empresa, Nova integração. Marque, na
API Pix, emitir e consultar cobranças imediatas, consultar Pix recebidos e criar e consultar
webhooks: o token que a aplicação pede leva esses escopos, e a integração sem um deles recusa o
token. O certificado e a chave são baixados uma vez, na criação, e o Client ID e o Client Secret
aparecem depois, no detalhe da integração.

Uma Conta tem a Efí ou o Inter, nunca os dois. Com as duas configurações, ela fica sem Pix integrado
até uma sair, as outras Contas seguem, e cada tentativa registra um erro que o
[alerta de erros](#vigia) manda ao mantenedor. A Efí não é oferecida a cliente até ser homologada.

O Pix integrado faz parte do plano Completo: configure a Efí ou o Inter só para Conta nele. Fora do
plano, a aplicação recusa cobrança nova mesmo com o PSP configurado, e o aplicativo não mostra o Pix
integrado; a cobrança já reservada ainda é consultada e confirmada. O Pix lançado à mão não depende do
PSP: o
administrador cadastra a chave Pix e a cidade em Configuração, e o aparelho mostra o QR estático.

### Webhook Pix

A Efí avisa o pagamento por um `POST` com o certificado de cliente dela. Quem o exige é o proxy, num
subdomínio só do aviso, `ECRX_CAIXA_WEBHOOK_DOMINIO`: o domínio do aplicativo não pede certificado,
porque o navegador do balcão abriria a escolha de um certificado instalado. O proxy confia só nas duas
autoridades intermediárias do webhook da Efí, a de produção e a de homologação, em
[`vps/efi/`](vps/efi), e não na raiz `Efi Pay Root CA`, que as duas compartilham: confiar nela
aceitaria qualquer certificado emitido abaixo dela. Uma Conta de teste em homologação e uma real em
produção convivem na máquina, e quem separa as Contas é o segredo da URL. Conferido o certificado, o
proxy passa a impressão digital dele à aplicação no cabeçalho `X-Ecrx-Caixa-Certificado-Efi`; o site do
aplicativo apaga esse cabeçalho, e a aplicação recusa o aviso sem ele, com `webhook.recusado
motivo=sem_certificado`. O Host diferente do nome pedido no TLS recebe 421 do proxy. No subdomínio, o
que não é `/api/webhooks/pix/` responde 404.

Para ligar o aviso de uma Conta no plano Completo, com a Efí já em `efi.env`:

1. No Registro.br, um registro A do subdomínio para o IP da VPS.
2. `ECRX_CAIXA_WEBHOOK_DOMINIO=<subdomínio>` em `/etc/ecrx-caixa/ecrx-caixa.env`, e o proxy recriado
   com `sh compose.sh up -d --wait proxy`, que pede o certificado do subdomínio.
3. O cadastro na Efí, com o id da Conta, que não identifica ninguém fora do banco:

```bash
sh compose.sh --profile cadastrar-webhook-pix run --rm -e ECRX_CAIXA_WEBHOOK_CONTA=<id da Conta> cadastrar-webhook-pix
```

A execução lê a credencial, o certificado e o par do webhook da Conta em `efi.env`, monta
`https://<subdomínio>/api/webhooks/pix/<_WEBHOOK_ID>?hmac=<_WEBHOOK_SECRET>&ignorar=` e faz o
`PUT /v2/webhook/<chave Pix>` na Efí. Antes de aceitar, a Efí manda uma requisição sem certificado,
que o proxy recusa, e depois uma notificação de teste com ele, que a aplicação responde com 204. Deu
certo quando o log traz `evento=webhook.cadastrado conta=<id>`; a recusa da Efí sai na exceção, com o
nome e a mensagem dela, como o mTLS não configurado ou a URL fora do ar. A URL não vai ao log. Rodar
de novo substitui o cadastro pelo mesmo; trocar o segredo pede o cadastro de novo.

**Troca das intermediárias.** As duas valem até 2033. Se a Efí trocar uma antes, o aperto de mão falha
no proxy e o aviso não chega à aplicação nem deixa linha no log dela: a cobrança Pix fica PENDENTE no
balcão, e a Efí tenta de novo por cerca de cinco horas. Nesse caso, baixe a cadeia nova de
`https://certificados.efipay.com.br/webhooks/`, confira com `openssl x509 -noout -subject -issuer` qual
certificado é a intermediária do webhook, ponha só ela no arquivo do ambiente, e recarregue o proxy.

**Inter.** O Inter avisa por um `POST` com o certificado de cliente dele, no subdomínio
`ECRX_CAIXA_WEBHOOK_DOMINIO_INTER`, num bloco próprio do proxy que confia só na autoridade do webhook
do Inter, em [`vps/inter/`](vps/inter). Hoje está lá só a do ambiente de homologação, a
`UAT Partners CDPJ Certificate Authority Intermediate`, que vale até 2034; a de produção sai do
Internet Banking da primeira Conta real, em Minhas integrações, Certificado Webhook, e entra como
`webhook-producao.crt` na mesma pasta e na linha `trust_pool` do bloco do Inter no Caddyfile. A mesma
autoridade emite o certificado de cada cliente da API do Inter, com o nome que o cliente dá à
integração: por isso o proxy repassa o sujeito do certificado no cabeçalho
`X-Ecrx-Caixa-Certificado-Inter`, e a aplicação só aceita `CN=Webhook` com `OU=webhook`, recusando
o resto com `webhook.recusado motivo=certificado`. Os outros sites do proxy apagam esse cabeçalho, e
o do Inter apaga o da Efí. Não há filtro por IP: o Inter publica uma lista, mas um aviso medido veio
de fora dela.

Para ligar o aviso de uma Conta do Inter, com ela já em `inter.env`:

1. No Registro.br, um registro A do subdomínio do Inter para o IP da VPS.
2. `ECRX_CAIXA_WEBHOOK_DOMINIO_INTER=<subdomínio>` em `/etc/ecrx-caixa/ecrx-caixa.env`, e o proxy
   recriado com `sh compose.sh up -d --wait proxy`.
3. O mesmo comando de cadastro acima, que escolhe o PSP pela configuração da Conta.

O Inter não chama a URL no cadastro: o log traz `evento=webhook.cadastrado conta=<id>` mesmo com o
subdomínio fora do ar, e só o primeiro aviso prova o caminho. Ele chama a URL exatamente como
cadastrada, `https://<subdomínio>/api/webhooks/pix/<_WEBHOOK_ID>?hmac=<_WEBHOOK_SECRET>`, sem
acrescentar nada. A recusa do Inter sai na exceção, com o título e as violações dele. Cada entrega,
com o corpo e o status que o aviso recebeu, aparece no Inter em `GET /pix/v2/webhook/callbacks`; o
aviso que falha volta até 4 vezes, depois de 20, 30, 60 e 120 minutos. No ambiente de homologação
do Inter, a cobrança paga continua ATIVA: por isso a aplicação decide pelo Pix recebido, consultado
pelo txid, e não pelo estado da cobrança.

Uma mudança na configuração vale quando o contêiner é recriado: `sh compose.sh up -d --wait` recria só
os que mudaram, e a troca da aplicação para o serviço, então vai na janela.

### Resumo do caixa por e-mail

Ao fechar um caixa numa Conta que não esteja suspensa, cada administrador ativo recebe por e-mail o resumo
daquele caixa: faturamento, total por forma de pagamento, sangrias, diferença e os três mais vendidos,
sem nome de pessoa. Quem não o quer desliga em Minha conta, e o pé do e-mail diz onde; o administrador
que pedir isso ao atendimento recebe esse caminho como resposta. Com todos desligados, a aplicação
registra `resumo.nao_enviado` no lugar de `resumo.enviado`. O envio sai pela API do Amazon SES em `sa-east-1`, pela porta 443, com a mesma
credencial do registro de remoções; nenhuma porta de SMTP é usada.

Sem `ECRX_CAIXA_RESUMO_REMETENTE`, o resumo fica desligado, e a aplicação registra
`resumo.desligado motivo=sem_remetente` ao subir. Para ligar, na ordem:

1. **Identidade no SES.** No console da AWS, região São Paulo, Amazon SES, Identities, criar a
   identidade de domínio `caixa.ecrxtecnologia.com.br`, com Easy DKIM (RSA de 2048 bits). O SES mostra
   três registros CNAME. Pelo assistente de configuração do SES, deixar desligados o Gerenciador
   Virtual de Capacidade de Entrega, o rastreamento de engajamento, a entrega otimizada, a validação
   automática, os IPs dedicados e o gerenciamento de locatários; e, na identidade, aba do conjunto de
   configurações, tirar o conjunto padrão que o assistente cria (`my-first-configuration-set`). O
   aplicativo não usa conjunto de configurações, e com um padrão ligado o envio é recusado por falta de
   permissão sobre ele.
2. **DNS no Registro.br.** Na zona de `ecrxtecnologia.com.br`, os três CNAME do DKIM, e um TXT em
   `_dmarc.caixa.ecrxtecnologia.com.br` com `v=DMARC1; p=none`. A identidade fica verificada quando o
   SES acha os CNAME, o que pode levar algumas horas.
3. **Permissão.** No IAM, acrescentar ao usuário da credencial de remoções uma política que só envia
   pela identidade e pelo remetente. No sandbox, o SES confere a permissão também contra cada
   destinatário verificado, e a recusa diz `not authorized to perform 'ses:SendEmail' on resource
   ...identity/<destinatário>`: por isso a lista leva também o endereço verificado da prova, que pode
   sair depois da saída do sandbox.

   ```json
   {
     "Version": "2012-10-17",
     "Statement": [{
       "Effect": "Allow",
       "Action": "ses:SendEmail",
       "Resource": [
         "arn:aws:ses:sa-east-1:<conta da AWS>:identity/caixa.ecrxtecnologia.com.br",
         "arn:aws:ses:sa-east-1:<conta da AWS>:identity/<endereço verificado da prova>"
       ],
       "Condition": {"StringEquals": {"ses:FromAddress": "resumo@caixa.ecrxtecnologia.com.br"}}
     }]
   }
   ```

4. **Remetente.** `ECRX_CAIXA_RESUMO_REMETENTE=resumo@caixa.ecrxtecnologia.com.br` em
   `/etc/ecrx-caixa/ecrx-caixa.env`, e a aplicação recriada na janela.
5. **Prova no sandbox.** Uma conta nova do SES começa no sandbox: só entrega para endereço verificado
   e no máximo 200 mensagens por dia. Verificar no SES o próprio endereço de administrador de uma Conta
   de teste no Completo, abrir e fechar um caixa nela e conferir o e-mail e a linha
   `resumo.enviado conta=<id> sessao=<id> destinatarios=1` no log.
6. **Saída do sandbox**, antes da primeira Conta real: no SES, Account dashboard, pedir o acesso de
   produção, com o tipo transacional, o site e a descrição do envio (um resumo por caixa fechado e um por
   semana, na segunda-feira, só ao administrador da Conta, que aceitou os termos e desliga cada um no
   aplicativo). A AWS pode pedir mais detalhes ou negar.

A linha `resumo.falhou` traz só o tipo do erro, porque a mensagem da AWS pode trazer o endereço do
destinatário. Para ler a mensagem, o mesmo envio pela linha de comando da AWS, com a credencial da
aplicação lida do arquivo, sem a chave no histórico do shell, e a imagem apagada no fim:

```bash
ID=$(sed -n 's/^ECRX_CAIXA_REMOCOES_AWS_ACCESS_KEY_ID=//p' /etc/ecrx-caixa/ecrx-caixa.env); SEGREDO=$(sed -n 's/^ECRX_CAIXA_REMOCOES_AWS_SECRET_ACCESS_KEY=//p' /etc/ecrx-caixa/ecrx-caixa.env)
docker run --rm -e AWS_ACCESS_KEY_ID="$ID" -e AWS_SECRET_ACCESS_KEY="$SEGREDO" amazon/aws-cli sesv2 send-email --region sa-east-1 --from-email-address resumo@caixa.ecrxtecnologia.com.br --destination ToAddresses=<destinatário> --content 'Simple={Subject={Data=Teste do resumo},Body={Text={Data=Teste}}}'
docker image rm amazon/aws-cli
```

Cada falha de envio deixa `resumo.falhou` em WARN, e o reenvio tenta de novo a cada 15 minutos. Passadas
24 horas do fechamento, a tentativa seguinte desiste com `resumo.abandonado` em ERROR, que o
[vigia de erros](#vigia) alerta. A Conta suspensa, ou sem administrador ativo que o queira, deixa
`resumo.nao_enviado` em INFO.

### Resumo da semana por e-mail

Na segunda-feira, a partir das 7h no fuso America/Bahia (10h UTC), cada administrador ativo que não o
desligou em Minha conta recebe o resumo da semana que terminou no domingo. Usa a identidade, a permissão e o
remetente do resumo do caixa: não há nada a mais para configurar.

A aplicação tenta de hora em hora, até as 23h (2h UTC da terça), e cada envio aceito fica em
`envio_do_resumo_semanal`, uma linha por administrador e semana. Reiniciar a aplicação na segunda-feira não
repete o e-mail: a volta seguinte manda só a quem não tem a linha. No log:

| Linha | Nível | O que diz |
|---|---|---|
| `resumo_semanal.volta semana=<segunda> contas=<n> enviados=<n> falhas=<n>` | INFO | Uma volta terminou; sai em toda volta, mesmo sem envio |
| `resumo_semanal.enviado conta=<id> semana=<segunda> destinatarios=<n>` | INFO | A Conta recebeu |
| `resumo_semanal.falhou conta=<id> semana=<segunda> erro=<tipo>` | WARN | Um envio falhou; a volta seguinte tenta de novo |
| `resumo_semanal.abandonado conta=<id> semana=<segunda> erro=<tipo e pilha>` | ERROR | Falhou na volta das 23h, a última; o [vigia de erros](#vigia) alerta |

A semana sem venda concluída não gera e-mail nem linha da Conta. Para saber se uma Conta recebeu, na pasta
`operacao/vps`, com o id dela pelo `read`:

```bash
read -rp 'Id da Conta: ' CONTA
sh compose.sh exec -T banco psql -U postgres -d ecrx_caixa -v conta="$CONTA" <<'FIM'
select semana, usuario_id, enviado_em from envio_do_resumo_semanal
where conta_id = :'conta'::uuid order by semana desc, enviado_em limit 10;
FIM
unset CONTA
```

**Enquanto o SES estiver no sandbox,** a Conta de teste que vender na semana e tiver um administrador com
endereço não verificado deixa uma linha `resumo_semanal.falhou` por volta e uma `resumo_semanal.abandonado` às
23h, que alerta. Verifique o endereço no SES ou desligue o resumo da semana daquele administrador.

Depois de restaurar uma cópia de antes do envio, as linhas da semana somem, e uma volta da mesma
segunda-feira manda o resumo outra vez.

## Banco

O PostgreSQL tem dois papéis. `ecrx_caixa` é o dono do banco, sem nenhum atributo de superusuário:
a aplicação, as migrations, a cópia, a restauração e o encerramento de Conta conectam com ele, e uma
consulta injetada com ele não executa comando na máquina do banco, não lê arquivo dela e não cria
papel. O superusuário `postgres` nenhum serviço usa. Ele serve ao primeiro `initdb`, em que
[`banco/criar-papel.sh`](vps/banco/criar-papel.sh) cria o papel e o banco, e à manutenção, que entra
pelo socket local do contêiner, sem senha, e que só o root da máquina alcança:

```bash
sh compose.sh exec banco psql -U postgres -d ecrx_caixa
```

O script roda só com o volume do banco vazio: na instalação nova, na restauração num projeto à parte e
na recriação da máquina. Num banco que já existe, mudar uma das duas senhas na configuração não muda
nada lá dentro. Para trocar a do papel, na janela, porque recria a aplicação: `\password ecrx_caixa`
na manutenção acima, a mesma em `ECRX_CAIXA_DB_PASSWORD`, e `sh compose.sh up -d --wait`.

## Identificação da empresa e canais de atendimento

A razão social, o CNPJ, o endereço, o número do WhatsApp e o e-mail de atendimento ficam em
[`frontend/src/identificacao.ts`](../frontend/src/identificacao.ts), e o aplicativo os mostra no rodapé de
toda tela, na entrada, nos termos de uso, no aviso de privacidade, em Plano e em Minha conta. Com algum em
branco, o CI reprova o commit. Trocar a empresa ou o endereço dela pede também a versão nova dos termos, a
data em `frontend/src/telas/versaoDosTermos.ts` e em `TermosDeUsoService.VERSAO_VIGENTE`.

| Canal | Atende | Configuração |
|---|---|---|
| WhatsApp Business, num número só da empresa | dúvida de uso, pedido de plano, código, senha esquecida do administrador, desistência nos 7 dias | backup em nuvem **desligado**, porque ele guardaria as conversas fora do Brasil; mensagem automática que confirma o recebimento |
| E-mail de atendimento, num provedor no Brasil | pedido sobre dados pessoais, encerramento da Conta, comunicação da ANPD, desistência nos 7 dias | local das mensagens e das cópias confirmado por escrito com o provedor; resposta automática que confirma o recebimento |

Os termos prometem a confirmação na hora e a resposta em até cinco dias; os pedidos sobre dados pessoais
têm os [prazos deles](#remoção-de-dados-e-encerramento-da-conta). O texto das duas confirmações:

> Recebemos a sua mensagem. A resposta chega em até cinco dias, e a do pedido sobre dados pessoais, em até
> quinze. Esta confirmação vale como recebimento do pedido de desistência ou de encerramento, se for o
> caso.

Se alguém mandar pelo WhatsApp um pedido sobre dados pessoais ou o encerramento, responda com o endereço do
e-mail e não peça o dado ali. **A conversa é exportada uma vez,** quando a Conta encerra ou desiste: pelo
próprio aplicativo, para o e-mail de atendimento, sem mídia, e depois apagada do aparelho. Ela fica no
e-mail cinco anos depois do encerramento, como prova do que foi contratado, e então é apagada. Até lá, só
existe no aparelho: perdido ele, sobram o pedido no sistema e o Pix no extrato.

O contato de quem ainda não é cliente é apagado seis meses depois da última conversa, ou na hora em que a
pessoa pedir para não receber mensagem. Uma vez por mês, veja quem passou desse prazo.

## Primeira publicação

Antes de ligar a publicação, o repositório no GitHub se chama `ecrx-caixa`: o CI publica as imagens com
o nome dele, e o compose da VPS as busca como `ghcr.io/elias-costa/ecrx-caixa` e
`ghcr.io/elias-costa/ecrx-caixa-copia`.

1. **Contratar a VPS** com AlmaLinux 9, sem painel. Antes de qualquer Conta real, confirmar por escrito
   com o fornecedor onde a máquina fica e se há backup dele; até a resposta, só Contas de teste.
2. **Domínio:** o registro A para o IP da VPS, sem registro AAAA, porque por IPv6 o encaminhamento de
   porta do Docker não preserva o endereço de origem. Antes da primeira Conta real, os dois
   [canais de atendimento](#identificação-da-empresa-e-canais-de-atendimento), com o local do e-mail
   confirmado por escrito como o da VPS; ele guarda também o registro de incidentes.
3. **Administrador.** Como root, pelo acesso inicial (na HostGator, `ssh -p 22022 root@<IP>`, porque o
   SSH vem na porta 22022, que o preparo mantém), um usuário com senha, para o sudo, e com a sua
   chave SSH em `~/.ssh/authorized_keys`, com dono dele e modo 600. O preparo recusa seguir sem essa
   chave, porque depois dele o SSH não aceita senha nem root.
4. **Chave do CI**, na máquina do mantenedor, fora do repositório:
   `ssh-keygen -t ed25519 -N '' -C ecrx-caixa-ci -f ecrx-caixa-ci`. A `.pub` vai para a VPS.
5. **Preparo**, como root:

   ```bash
   dnf -y install git
   git clone https://github.com/Elias-Costa/ecrx-caixa.git /opt/ecrx-caixa/repositorio
   sh /opt/ecrx-caixa/repositorio/operacao/vps/preparar.sh <administrador> <arquivo .pub do CI>
   ```

6. **AWS:** a chave da cópia, o bucket, o usuário do IAM e a credencial de leitura, como em
   [Cópia de hora em hora](#cópia-de-hora-em-hora-cifrada), e o bucket separado de remoções, com a
   regra de 45 dias, credencial de gravação para a aplicação e leitura para a restauração, como em
   [Remoção](#remoção-de-dados-e-encerramento-da-conta).
7. **Vigia:** os cinco checks, como em [Vigia](#vigia).
8. **Configuração:** preencher `/etc/ecrx-caixa/ecrx-caixa.env`.
9. **GitHub**, nas configurações do repositório:
   - o segredo `VPS_CHAVE_DE_IMPLANTACAO`, com o conteúdo da chave privada do CI;
   - a variável `VPS_ENDERECO`, com o IP ou o domínio da VPS;
   - a variável `VPS_PORTA_SSH`, com a porta do SSH da VPS, 22022 na HostGator; sem ela, o CI usa a 22;
   - a variável `VPS_CHAVE_DO_HOST`, com a chave pública do host no formato
     `ssh-ed25519 AAAA...`, lida na própria VPS em `/etc/ssh/ssh_host_ed25519_key.pub`, sem o
     comentário do fim;
   - a variável `PUBLICAR_NA_VPS`, com `true`.
10. **Conta e `main` no GitHub:**
    - a verificação em duas etapas na conta, por aplicativo autenticador ou chave de segurança;
    - nenhum token clássico com `write:packages` na conta: quem publica os pacotes é só o job
      `publicar` (ver [Dependências presas](#dependências-presas));
    - em **Settings**, **Rules**, **Rulesets**, duas regras para o ramo padrão. A primeira, sem
      ninguém na lista de exceção, com **Restrict deletions** e **Block force pushes**. A segunda,
      com **Require status checks to pass** e os dois jobs do CI, `Testes, build e lint` e
      `Avisos de segurança das dependências`, vindos do GitHub Actions, e o papel
      **Repository admin** na lista de exceção. São duas porque a exceção de uma regra vale para
      todas as restrições dela: o push direto do administrador continua entrando antes do CI, como
      hoje, e o force push no `main` não passa para ninguém. O deploy já só pega commit verde; os
      jobs obrigatórios valem para o pull request, o do Dependabot inclusive;
    - depois do primeiro push com o [`dependabot.yml`](../.github/dependabot.yml), conferir em
      **Insights**, **Dependency graph**, **Dependabot**, que os três ecossistemas rodaram sem erro.
11. **Imagens:** um push no `main` publica as duas imagens. Na primeira vez, conferir na página dos
    pacotes do GitHub que os dois são públicos: a VPS os baixa sem credencial.
12. **Primeiro deploy**, pelo botão **Run workflow**. Sem versão no ar ainda, ele vai a qualquer hora.
    A aplicação sobe, aplica as migrations, e o proxy obtém o certificado do domínio.
13. **Tarefas agendadas:** `systemctl start ecrx-caixa-implantar.timer ecrx-caixa-copia.timer
    ecrx-caixa-vigia.timer ecrx-caixa-recusas.timer ecrx-caixa-erros.timer`.
14. **Memória:** `sh compose.sh exec app cat /sys/fs/cgroup/memory.max` tem de dar 1073741824, o
    limite em que a JVM foi medida.
15. **Banco:** `sh compose.sh exec banco psql -U postgres -tAc "select rolsuper, rolcreaterole,
    rolcreatedb from pg_roles where rolname = 'ecrx_caixa'"` tem de dar `f|f|f`, e
    `sh compose.sh exec banco psql -U postgres -tAc "select distinct usename from pg_stat_activity
    where datname = 'ecrx_caixa'"`, só `ecrx_caixa`.
16. **Borda:** conferir pelo access log, como em [Borda](#borda). Conferir também o limite de conexões:
    `systemctl is-active ecrx-caixa-limite` dá `active`, `nft list table inet ecrx_caixa_limite`
    mostra a regra, e `ss -ltn` mostra o 80 e o 443 só em `0.0.0.0`, sem escuta IPv6.
17. **Contas de teste** pelo [seed](#criar-uma-conta), com o plano completo ativado pelo
    [pedido de plano](#pedido-de-plano-e-código-de-ativação); a [carga](#carga-de-correção); e a
    [restauração](#restauração) pelos dois caminhos.

## Borda

O proxy termina o HTTPS e fala com a aplicação por HTTP, pela rede interna dos contêineres. Ele
descarta o `X-Forwarded-For` que vem do cliente e põe no lugar o endereço de quem se conectou a ele,
junto do `X-Forwarded-Proto`. No ensaio local, um `X-Forwarded-For` forjado mandado ao proxy não chegou
à aplicação.

A aplicação lê esse cabeçalho da direita para a esquerda: descarta os saltos da rede interna, e o
primeiro endereço fora dela é a origem. O que o cliente escreve à esquerda nunca é lido, mesmo que
chegasse. O `X-Forwarded-Proto` diz se a requisição chegou por HTTPS, e é o que faz a resposta levar o
`Strict-Transport-Security`.

Se aparecer um salto público entre o proxy e a aplicação, `ECRX_CAIXA_PROXIES_CONFIAVEIS` o
declara, sem novo build: CIDRs separados por vírgula, com a barra mesmo para um endereço só (`/32`),
porque sem nenhuma barra o valor é lido como expressão regular. Até lá, a origem passa a ser esse
salto: a falha é fechada, e nenhum endereço escrito pelo cliente vira origem.

**Porta de origem.** Cada `reverse_proxy` escreve no `X-Ecrx-Caixa-Porta-De-Origem` a porta de quem se
conectou ao proxy, por cima do que o cliente mandar, para os [registros de acesso](#registros-de-acesso):
com o IPv4 compartilhado de uma operadora, só a porta individualiza o acesso. A aplicação só lê o
cabeçalho quando a conexão vem de proxy confiável, a mesma regra do `X-Forwarded-For`; de outra origem,
vale a porta da própria conexão. Não é o `X-Forwarded-Port`, que a aplicação lê como a porta em que ela
foi chamada. Com um salto público entre o proxy e a aplicação, a porta escrita seria a do salto: ele
teria de mandar a porta do cliente, e o proxy, de repassá-la.

O proxy não tem access log: quem registra cada uso é a aplicação, nos registros de acesso, só a
requisição autenticada e sem o caminho; o endereço de quem é recusado vai aos eventos de segurança dela.

**Compressão.** O proxy comprime a resposta para quem manda `Accept-Encoding`, com zstd antes de gzip,
acima de 512 bytes: o aplicativo e o JSON da API. Quem não manda o cabeçalho recebe a resposta como
antes. No ensaio, o JS do aplicativo caiu de 491.120 para 150.266 bytes com zstd e 151.756 com gzip,
com o corpo descomprimido idêntico. A API vai junto porque o token viaja no cabeçalho `Authorization`, e
não num cookie que o navegador mandaria sozinho: o tamanho da resposta comprimida não serve para
adivinhar um segredo. O corpo da requisição não é comprimido nem descomprimido.

**Tamanho do corpo.** A aplicação recusa com 413, em Problem Details e com a explicação em português, o
corpo acima do limite da rota: 4 KB no login, 256 KB no aviso de pagamento Pix e 512 KB no resto, o
lote de sincronização incluído. O pedido que declara o tamanho é recusado pelo cabeçalho, sem ser
lido; o que chega em partes é contado enquanto é lido. O aviso Pix só tem o corpo lido depois de
conferidos o certificado e o segredo. O proxy tem um teto único de 1 MiB, o dobro do maior limite da
aplicação. Com a aplicação de pé, quem recusa é ela, ao ler o cabeçalho ou ao passar do limite da rota,
e o aplicativo mostra a explicação; o teto só age quando ela ainda não respondeu, cortando a
transferência em 1 MiB com um 502, e nenhum corpo maior chega a ela. No ensaio, os 40 MB da auditoria
pelo proxy receberam o 413 da aplicação em menos de um décimo de segundo. Ao mudar um limite em
`src/main/java/br/com/caixasimples/shared/web/LimiteDoCorpoFilter.java`, confira que o teto do
[Caddyfile](vps/Caddyfile) continua acima do maior deles. No envio da fila, o 413 é recusa como as
outras: o lote fica com a falha visível, nada sai da fila, e a rodada seguinte o reenvia.

**Conexões por origem.** Cada endereço IPv4 tem até 50 conexões abertas ao mesmo tempo com o proxy. Quem
conta é o kernel, pela tabela de [`vps/limite-de-conexoes.nft`](vps/limite-de-conexoes.nft), antes de o
proxy aceitar a conexão; a conexão nova acima do limite é descartada, o cliente a tenta de novo sozinho,
e ela entra quando outra daquela origem fechar. Sem o limite, mil conexões simultâneas de uma única
máquina esgotavam os 128 MB do proxy, que caía, e quem estava do outro lado ficava sem resposta enquanto
o ataque durasse. No ensaio, com ele, as mesmas mil não derrubaram o proxy, outra origem foi atendida
durante a rajada, e a carga de correção de três Contas atrás de um só endereço passou com seis conexões.
O navegador abre até seis por servidor, então cabem oito aparelhos atrás do mesmo endereço no pior caso.
Quem divide o endereço com um atacante, num NAT de operadora por exemplo, fica sem conexão nova enquanto
ele segura os 50 lugares: as conexões já abertas continuam, e, quando o navegador desiste da nova, o
aplicativo vende sem rede e envia a fila depois. Muitas origens juntas não são contidas: o proxy aguenta
cerca de 500 conexões simultâneas no pior caso medido.

```bash
# A regra, com o contador de conexões descartadas, e as origens com conexão aberta agora.
nft list table inet ecrx_caixa_limite
```

Para mudar o limite, troque o número no arquivo e rode o [preparo](vps/preparar.sh) de novo, que copia o
arquivo para `/etc/nftables/` e recarrega a tabela sem derrubar conexão.

**Conferir depois de publicar**, na janela, porque recriar a aplicação para o serviço. Ligue o access
log do Tomcat por um arquivo a mais por cima do compose, faça uma requisição de um aparelho cujo IP
público você conhece, e leia o arquivo. O primeiro campo tem de ser o seu IP; o segundo mostra o
cabeçalho como chegou; o quarto, a porta de origem, um número. Depois recrie a aplicação sem o arquivo e apague-o.

```bash
cat > /root/borda.yaml <<'FIM'
services:
  app:
    environment:
      SERVER_TOMCAT_ACCESSLOG_ENABLED: "true"
      SERVER_TOMCAT_ACCESSLOG_DIRECTORY: /tmp
      SERVER_TOMCAT_ACCESSLOG_REQUEST_ATTRIBUTES_ENABLED: "true"
      SERVER_TOMCAT_ACCESSLOG_PATTERN: "%a %{X-Forwarded-For}i %{X-Forwarded-Proto}i %{X-Ecrx-Caixa-Porta-De-Origem}i %r %s"
FIM
ECRX_CAIXA_COMPOSE_ADICIONAL=/root/borda.yaml sh compose.sh up -d --wait app
sh compose.sh exec app sh -c 'cat /tmp/access_log.*.log'
sh compose.sh up -d --wait app && rm /root/borda.yaml
```

## Saúde da aplicação

O healthcheck do compose consulta `/actuator/health/liveness` a cada 5 segundos, depois de até 180
segundos de subida. É ele que diz ao deploy que a versão nova está de pé. O Docker não reinicia um
contêiner que fica doente, só o que termina: sem memória, a JVM termina, e o Docker a sobe de novo;
uma aplicação travada aparece no [vigia](#vigia), que confere a mesma rota pelo domínio.

Nenhuma sonda consulta o banco. Com o banco fora do ar, a instância continua de pé e as requisições
que dependem dele falham até ele voltar; uma sonda que consultasse o banco tiraria do ar uma aplicação
sem defeito, sem trazer o banco de volta. A instância só começa a responder depois das migrations,
então a sonda sem banco não deixa passar no deploy uma instância que não o alcança.

`/actuator/health` consulta o banco e serve para conferência à mão. Nenhum outro endpoint do
Actuator é exposto: qualquer outro caminho sob `/actuator` recebe a página do aplicativo, como toda
rota desconhecida fora de `/api`.

## Criar uma Conta

Conta nasce pelo seed: uma execução avulsa da imagem, com o perfil `seed` e sem servidor web, que
cria a Conta com o administrador e termina. Nunca no serviço. Rodar de novo com o mesmo e-mail não
cria nada.

**Na VPS**, como root. O nome e o tipo do negócio, o e-mail e a senha são lidos pelo `read`, a senha
sem eco, e o histórico do shell guarda só os comandos: nada que identifica o administrador fica nele.

```bash
read -rp 'Nome do negócio: ' ECRX_CAIXA_SEED_NOME_NEGOCIO && export ECRX_CAIXA_SEED_NOME_NEGOCIO
read -rp 'Tipo do negócio (cafeteria, ou Enter para nenhum): ' ECRX_CAIXA_SEED_TIPO_NEGOCIO && export ECRX_CAIXA_SEED_TIPO_NEGOCIO
read -rp 'E-mail do administrador: ' ECRX_CAIXA_SEED_EMAIL && export ECRX_CAIXA_SEED_EMAIL
read -rsp 'Senha provisória: ' ECRX_CAIXA_SEED_SENHA && echo && export ECRX_CAIXA_SEED_SENHA
sh compose.sh --profile seed run --rm seed
unset ECRX_CAIXA_SEED_NOME_NEGOCIO ECRX_CAIXA_SEED_TIPO_NEGOCIO ECRX_CAIXA_SEED_EMAIL ECRX_CAIXA_SEED_SENHA
```

O tipo é opcional e decide o catálogo sugerido (RF32): com `cafeteria`, o primeiro login do
administrador copia para Produtos os oito itens da cafeteria, com o preço zerado para ele preencher. Em
branco, ou com um tipo sem catálogo, Produtos começa vazio. Hoje só a cafeteria tem catálogo.

O log termina com `Conta <id> criada`. A senha passa pela mesma política de qualquer senha, inclusive
a verificação de vazamento, e é provisória: no primeiro acesso, o aplicativo só mostra a tela de troca,
o servidor recusa com 403 toda outra rota da API enquanto ela valer, e a senha que você escolheu deixa
de valer quando o administrador escolhe a dele. Entregue-a por um
canal diferente do que leva o e-mail.

Depois da senha, o administrador só vê os termos de uso até aceitá-los em nome da Conta; o aceite
fica gravado com a versão, o instante e quem aceitou. Os operadores nunca passam por essa tela. Quando
os termos ganham uma versão nova, com a data e a constante do servidor e do aplicativo trocadas
juntas, o administrador de cada Conta aceita de novo no acesso seguinte.

**No ensaio local**, pelo mesmo serviço; ver [Ensaio local](#ensaio-local).

## Conta comprometida ou administrador sem acesso

O administrador resolve sozinho, no aplicativo, a maior parte dos casos, na tela Minha conta:

- **senha vazada:** troca a senha, informando a atual; todos os outros aparelhos dele saem na
  requisição seguinte; e confere se os dois resumos por e-mail continuam como ele deixou, porque desligá-los
  é o que alguém com o acesso dele faria para os números não chegarem (os eventos
  `resumo_por_email.definido` e `resumo_semanal_por_email.definido` mostram quando e de onde);
- **aparelho perdido ou furtado, senha intacta:** Sair de todos os aparelhos, inclusive o que ele
  está usando, e entra de novo;
- **operador que esqueceu a senha, ou cujo aparelho sumiu:** o administrador redefine a senha dele na
  tela Usuários; os aparelhos do operador saem, e ele troca a senha provisória ao entrar.

Um aparelho sem rede só é alcançado quando volta a falar com o servidor. O que ele registrou sem rede
fica guardado nele e só é enviado quando o mesmo usuário entrar de novo ali.

Sobram para você dois casos, os dois com o administrador fora do aplicativo: ele esqueceu a senha e
não há outro administrador, ou alguém descobriu a senha, trocou-a e o trancou fora. Não há
recuperação por e-mail. A saída é a execução avulsa `redefinir-senha`, que pela aplicação, e não por
SQL, confere que o e-mail é de um administrador, passa a senha provisória pela política de senha,
inclusive a verificação de vazamento, grava a senha como provisória e derruba os aparelhos de
**todos** os usuários da Conta, o que tira também quem tomou a Conta e redefiniu a senha de um
operador.

1. **Confirme quem pede** por um canal que você já conhecia antes do pedido, como o telefone do
   contrato, e não pelo e-mail da Conta, que pode estar nas mãos de quem a tomou. O pedido chega pelo
   WhatsApp: se o número não é o do contrato, ligue para o do contrato.
2. **Na VPS**, como root, com o e-mail e a senha provisória lidos pelo `read`, a senha sem eco, para
   nenhum dos dois ficar no histórico do shell:

   ```bash
   read -rp 'E-mail do administrador: ' ECRX_CAIXA_REDEFINICAO_EMAIL && export ECRX_CAIXA_REDEFINICAO_EMAIL
   read -rsp 'Senha provisória: ' ECRX_CAIXA_REDEFINICAO_SENHA && echo && export ECRX_CAIXA_REDEFINICAO_SENHA
   sh compose.sh --profile redefinir-senha run --rm redefinir-senha
   unset ECRX_CAIXA_REDEFINICAO_EMAIL ECRX_CAIXA_REDEFINICAO_SENHA
   ```

   O log termina com `Senha provisória definida na Conta <id>; acessos de <n> usuários revogados`.
   E-mail de operador, ou desconhecido, termina com erro, sem gravar nada.
3. **Entregue a senha provisória** por ligação ao telefone do contrato, e não escrita na conversa do
   WhatsApp, que fica guardada. O aplicativo pede a troca no primeiro acesso.
4. **Com o administrador de volta**, peça que ele confira a tela Usuários: usuário que ele não criou
   é inativado, e operador que não consegue entrar tem a senha redefinida por ele.
5. **No log**, os [eventos de segurança](#a-vps) da Conta nos últimos 7 dias mostram de que origens
   vieram os logins, as recusas e as ações do administrador; uma origem que não é a do negócio aponta
   quem a tomou:

   ```bash
   journalctl CONTAINER_NAME=ecrx-caixa-app-1 --since -7d | grep 'conta=<uuid da Conta>'
   ```

Trocar `ECRX_CAIXA_JWT_SECRET` também derruba todos os aparelhos, mas de **todas** as Contas, e não
muda senha nenhuma; fica para a suspeita de que a chave dos tokens vazou.

Uma Conta tomada por outra pessoa é um incidente de segurança: siga também
[Incidente de segurança](#incidente-de-segurança).

## Suspensão de uma Conta

Os termos de uso permitem suspender na hora o acesso de uma Conta em dois casos, e só neles: uso ilegal
do serviço ou ataque a ele, como a rajada de recusas vinda dos aparelhos da própria Conta. Não é a
suspensão pelo atraso da mensalidade, que tira só os recursos pagos e acaba com a renovação, nem o
encerramento, que tem trinta dias de aviso e segue
[Remoção de dados e encerramento da Conta](#remoção-de-dados-e-encerramento-da-conta). A Conta tomada
por outra pessoa segue [Conta comprometida](#conta-comprometida-ou-administrador-sem-acesso): suspensa,
ela tiraria do dono o acesso de que ele precisa para retomá-la.

A execução avulsa `suspender-conta` grava pela aplicação, e não por SQL, o instante da suspensão na
Conta e derruba os aparelhos de **todos** os usuários dela. Enquanto a Conta está suspensa:

- o aparelho já entrado recebe 401 na requisição seguinte e volta à tela de entrada;
- o login com a senha certa responde 403 com `O acesso desta Conta está suspenso. O administrador
  recebeu o aviso por e-mail.`, e a senha errada continua com a recusa de sempre;
- o que os aparelhos registraram sem rede fica guardado em cada um, sem ser aplicado, e só é enviado
  quando o mesmo usuário entrar ali de novo, depois do reverso; o aparelho sem rede continua operando
  até reconectar;
- o aviso Pix da Efí continua concluindo a Venda, porque o pagamento já aconteceu no PSP;
- os dados ficam como estão, e as cópias seguem.

1. **Ache o id da Conta.** Num ataque, ele está nos [eventos de segurança](#3-avaliar), no campo
   `conta=`. Pelo nome do negócio, lido pelo `read`, como root, na pasta `operacao/vps`:

   ```bash
   read -rp 'Nome do negócio: ' NEGOCIO
   sh compose.sh exec -T banco psql -U postgres -d ecrx_caixa -v negocio="$NEGOCIO" <<'FIM'
   select id, nome_negocio, suspensa_em from conta where nome_negocio ilike '%' || :'negocio' || '%';
   FIM
   unset NEGOCIO
   ```

2. **Suspenda**, com o id lido pelo `read`:

   ```bash
   read -rp 'Conta: ' ECRX_CAIXA_SUSPENSAO_CONTA && export ECRX_CAIXA_SUSPENSAO_CONTA
   sh compose.sh --profile suspender-conta run --rm suspender-conta
   unset ECRX_CAIXA_SUSPENSAO_CONTA
   ```

   O log termina com `evento=conta.suspensa conta=<id> usuarios=<n>`, o número de usuários cujos
   aparelhos saíram. Rodar de novo diz desde quando a Conta já estava suspensa e não muda nada; um id
   que não é de Conta nenhuma termina com erro, sem gravar nada.
3. **Avise no mesmo dia** todos os administradores ativos da Conta, pelo e-mail de atendimento, pelo
   [modelo D](#modelos), com os e-mails lidos como em [Avisar cada Conta afetada](#4-avisar-cada-conta-afetada).
   O aviso segue na conversa do [registro do incidente](#6-registrar). O motivo vai só a eles, e não à
   tela de entrada, que o funcionário também vê.
4. **Quando o motivo acabar**, devolva o acesso:

   ```bash
   read -rp 'Conta: ' ECRX_CAIXA_SUSPENSAO_CONTA && export ECRX_CAIXA_SUSPENSAO_CONTA
   sh compose.sh --profile reativar-conta run --rm reativar-conta
   unset ECRX_CAIXA_SUSPENSAO_CONTA
   ```

   O log termina com `evento=conta.reativada conta=<id>`. Todos os usuários entram de novo com as
   próprias senhas: nenhum token de antes da suspensão volta a valer. Avise os administradores pelo
   modelo E, na mesma conversa.

## Incidente de segurança

Incidente de segurança é um evento adverso confirmado que quebra o sigilo, a integridade, a
disponibilidade ou a autenticidade de dado pessoal: o banco ou uma cópia lidos por quem não devia, uma
Conta tomada, um segredo vazado com sinal de uso, dados perdidos sem cópia. O sinal pode vir do
[alerta de recusas](#vigia), de um administrador sem acesso
([Conta comprometida](#conta-comprometida-ou-administrador-sem-acesso)), do vigia da máquina ou da
cópia, do fornecedor ou de quem achou uma falha. A suspeita ainda não confirmada passa pelos passos 1 a
3; confirmada, por todos.

O ECRX Caixa tem dois papéis aqui. Dos dados dos Clientes e dos funcionários de uma Conta ele é
operador: quem os decide é a Conta, e é ela quem comunica à ANPD e a essas pessoas. Do cadastro da
Conta e do administrador (nome do negócio, nome, e-mail de acesso e resumo da senha do administrador),
dos registros de segurança e dos [registros de acesso](#registros-de-acesso) ele é controlador, e
comunica ele mesmo. Os prazos contam do dia em que
se soube que o incidente alcançou dado pessoal; os da ANPD e do titular são os da Resolução CD/ANPD
nº 15/2024, contados em dobro para o agente de tratamento de pequeno porte:

| A quem | Prazo | Quando |
|---|---|---|
| O administrador de cada Conta afetada | 2 dias úteis, como os termos de uso prometem | Sempre que o incidente alcançar dado da Conta, com o que já se souber |
| A ANPD | 6 dias úteis; o complemento, em até 40 dias úteis da comunicação | Risco ou dano relevante no que é do ECRX Caixa |
| Os titulares do que é do ECRX Caixa | 6 dias úteis; a declaração à ANPD de que foram comunicados, em até 3 dias úteis depois | Idem |
| O registro do incidente | Feito no incidente e guardado 5 anos | Todo incidente confirmado, comunicado ou não |

### 1. Conter

- **Uma origem atacando**, achada no log como no [alerta de recusas](#vigia): bloqueie-a no limite de
  conexões, com o endereço lido pelo `read`, como root:

  ```bash
  read -rp 'Origem a bloquear: ' ORIGEM
  nft insert rule inet ecrx_caixa_limite encaminhamento ip saddr "$ORIGEM" ct status dnat counter drop
  ```

  Todo pacote dessa origem às portas do proxy passa a ser descartado, inclusive das conexões já
  abertas. A regra some quando o limite é recarregado, pelo preparo ou pelo `ecrx-caixa-limite`, ou
  quando a máquina reinicia. Para tirá-la antes, `nft -a list chain inet ecrx_caixa_limite
  encaminhamento` mostra o `handle` dela, e `nft delete rule inet ecrx_caixa_limite encaminhamento
  handle <número>` a apaga.
- **Um segredo vazado:** troque-o. A chave dos tokens derruba os aparelhos de todas as Contas; a senha
  do banco, como em [Banco](#banco); o segredo dos planos invalida os códigos ainda não aplicados
  ([Pedido de plano](#pedido-de-plano-e-código-de-ativação)); as credenciais Pix de uma Conta são
  trocadas por ela na Efí e depois em `efi.env`; a chave do CI é gerada de novo, como na
  [primeira publicação](#primeira-publicação); a chave das cópias ganha um par novo, e as cópias antigas
  expiram sozinhas.
- **Uma Conta tomada:** os passos de
  [Conta comprometida](#conta-comprometida-ou-administrador-sem-acesso).
- **Uma Conta em uso ilegal ou atacando o serviço,** que os termos permitem suspender na hora, com aviso
  ao administrador no mesmo dia: [Suspensão de uma Conta](#suspensão-de-uma-conta). Os pedidos que
  continuarem chegando dos aparelhos dela são recusados e contam no alerta de recusas; a origem que
  atacar de fora deles pode ser bloqueada como acima. Se nada bastar, `sh compose.sh stop app` para o
  serviço de todas as Contas até resolver.

### 2. Preservar

O journald guarda 7 dias. Antes que o período do incidente expire, tire-o da máquina, cifrado para a
chave pública das cópias, e apague-o da VPS. Parar ou reiniciar a aplicação não apaga o journald. Como
root, na pasta `operacao/vps`, com o início em UTC, o fuso da máquina, e o seu usuário de administrador
no lugar de `<administrador>`:

```bash
chave=$(sed -n 's/^ECRX_CAIXA_COPIA_CHAVE_PUBLICA=//p' /etc/ecrx-caixa/ecrx-caixa.env)
arquivo=/home/<administrador>/incidente-$(date -u +%Y%m%dT%H%MZ).log.age
journalctl --since '<AAAA-MM-DD HH:MM>' -o short-iso-precise \
  | sh compose.sh --profile copia run --rm -T --no-deps --entrypoint age copia -r "$chave" > "$arquivo"
chown <administrador> "$arquivo"
```

São os logs da máquina inteira, com os acessos por SSH, e não só os da aplicação. Do seu computador,
`scp -P <porta do SSH> <administrador>@<VPS>:incidente-*.log.age .`, e depois, na VPS, `rm "$arquivo"`. Para ler,
`age -d -i <arquivo da chave privada> <arquivo>`, ou pela imagem da cópia, como a chave foi gerada. O
arquivo fica com você até o incidente fechar, ou, se ele foi comunicado à ANPD, até o processo dela
terminar, e então é apagado; o registro do incidente guarda o resumo.

Os [registros de acesso](#registros-de-acesso) não precisam ser preservados, porque já ficam 6 meses, e
não entram na investigação: a base deles é a obrigação legal, e só saem por ordem judicial. O que o
incidente pede deles é saber se alguém os leu, no passo seguinte.

### 3. Avaliar

As Contas e as origens envolvidas estão nos [eventos de segurança](#a-vps):

```bash
journalctl CONTAINER_NAME=ecrx-caixa-app-1 --since -7d | grep evento= | grep -oE 'conta=[^ ]+' | sort | uniq -c
journalctl CONTAINER_NAME=ecrx-caixa-app-1 --since -7d | grep 'conta=<uuid da Conta>' | grep -oE 'origem=[^ ]+' | sort | uniq -c
```

Quem leu, escreveu ou mexeu na pasta dos registros de acesso fora dos contêineres, pelo auditd, e as
consultas feitas pelo script, pelo inventário. Uma leitura que não corresponde a uma consulta do
inventário é incidente sobre os registros de acesso, de que o ECRX Caixa é controlador:

```bash
ausearch -k ecrx-caixa-acessos -i --start <AAAA-MM-DD>
cat /var/log/ecrx-caixa/inventario-dos-acessos.log
```

O número de titulares de cada Conta, pela manutenção do banco: os Clientes não removidos e os usuários,
inclusive os inativos, que guardam o nome:

```bash
sh compose.sh exec -T banco psql -U postgres -d ecrx_caixa <<'FIM'
select c.id,
       (select count(*) from cliente cl where cl.conta_id = c.id and cl.removido_em is null) as clientes,
       (select count(*) from usuario u where u.conta_id = c.id) as usuarios
from conta c order by c.id;
FIM
```

Há risco ou dano relevante quando o incidente pode afetar significativamente os titulares, impedindo o
uso do serviço ou causando dano material ou moral, fraude ou roubo de identidade, e envolve ao menos um
destes: dado de autenticação, como a credencial, que é o e-mail e o resumo da senha; dado financeiro,
como a chave Pix e as credenciais da Efí de uma Conta; dado em larga escala; dado sensível, sob sigilo ou
de criança, adolescente ou idoso. Sem risco relevante, nada vai à ANPD nem aos titulares do que é do
ECRX Caixa, e o motivo vai ao registro. O aviso à Conta afetada sai do mesmo jeito: é ela quem avalia
o risco dos seus Clientes e funcionários.

### 4. Avisar cada Conta afetada

Pelo e-mail de atendimento, a todos os administradores ativos da Conta, pelo modelo A, com o que já se
souber; o que vier depois segue na mesma conversa, e o ECRX Caixa responde o que a Conta precisar
para a comunicação dela. Os e-mails dos administradores, pela manutenção do banco:

```bash
read -rp 'Conta: ' CONTA
sh compose.sh exec -T banco psql -U postgres -d ecrx_caixa -v conta="$CONTA" <<'FIM'
select cr.email from usuario u join credencial cr on cr.usuario_id = u.id
where u.conta_id = :'conta' and u.perfil = 'ADMIN' and u.ativo;
FIM
```

### 5. Comunicar o que é do ECRX Caixa

Com risco ou dano relevante no cadastro da Conta e do administrador ou nos registros de segurança:

- **à ANPD**, pelo formulário eletrônico de comunicação de incidente, no site dela, declarando que o
  ECRX Caixa é agente de tratamento de pequeno porte. O formulário pede: a natureza e a categoria
  dos dados; o número de titulares afetados e o total de titulares das atividades afetadas; as medidas
  de segurança de antes e de depois; os riscos e os impactos; o motivo da demora, se houver; as medidas
  para reverter ou mitigar; a data do incidente e a do conhecimento; a identificação do controlador e
  de quem o representa; a descrição e a causa. O que faltar vai como complemento;
- **a cada administrador alcançado**, pelo e-mail dele, pelo modelo B, em linguagem simples; depois, a
  declaração à ANPD de que eles foram comunicados, e por qual meio;
- **a quem só aparece no log por um endereço**, sem nome nem contato, e por isso não identificável: o
  aviso no aplicativo, na tela de login, por ao menos três meses.

### 6. Registrar

Todo incidente confirmado, comunicado ou não, vira uma mensagem no e-mail de atendimento, numa pasta
de incidentes, pelo modelo C; as comunicações à Conta, aos titulares e à ANPD seguem na mesma conversa.
O registro fica cinco anos e depois é apagado.

### Modelos

**A. Aviso à Conta afetada**, a todos os administradores ativos dela:

```text
Assunto: Incidente de segurança com dados da sua Conta no ECRX Caixa

Em <data>, soubemos de um incidente de segurança que alcançou dados da Conta <nome do negócio>.

O que aconteceu: <descrição e causa, se conhecida>. Quando: <data do incidente, se conhecida>.
Que dados: <por exemplo, nomes e contatos de Clientes, nomes e e-mails de usuários, vendas>.
Quantas pessoas: <Clientes e usuários da Conta alcançados>.
Riscos para essas pessoas: <o que pode acontecer>.
Como os dados estavam protegidos e o que já fizemos: <medidas de antes e de depois>.
O que a Conta pode fazer: <por exemplo, trocar senhas, conferir a tela Usuários, avisar Clientes>.

A Conta decide sobre os dados dos seus Clientes e funcionários e avalia se comunica o incidente à
ANPD e a eles. O ECRX Caixa, <identificação>, trata esses dados em nome da Conta e responde nesta
conversa o que ela precisar para isso. Este aviso traz o que já sabemos; o resto vem aqui.
```

**B. Comunicação ao administrador titular:**

```text
Assunto: Incidente de segurança com o seu cadastro no ECRX Caixa

Em <data do conhecimento>, soubemos de um incidente de segurança que alcançou o seu cadastro de
administrador no ECRX Caixa.

Que dados: <por exemplo, o nome, o e-mail de acesso, o resumo protegido da senha, o nome do negócio>.
Como estavam protegidos: <por exemplo, a senha guardada só como resumo, a conexão cifrada>.
Riscos para você: <o que pode acontecer>.
O que já fizemos e o que ainda faremos: <medidas>.
O que recomendamos: <por exemplo, trocar a senha aqui e onde ela se repita, desconfiar de mensagem
que peça a senha>.
<Só se passou do prazo: por que esta comunicação demorou.>

Para qualquer dúvida, responda este e-mail.
```

**C. Registro do incidente:**

```text
Assunto: Incidente <AAAA-MM-DD>, <resumo em poucas palavras>

1. Data em que se soube do incidente:
2. Circunstâncias: o que aconteceu, como foi notado, a causa, se conhecida:
3. Natureza e categoria dos dados afetados:
4. Número de titulares afetados, por Conta e no que é do ECRX Caixa:
5. Avaliação do risco e dos possíveis danos aos titulares:
6. Medidas de correção e de mitigação:
7. Comunicações feitas, a cada Conta, à ANPD e aos titulares, com a data e o meio
   (as mensagens seguem nesta conversa):
8. Sem comunicação à ANPD e aos titulares, o motivo:
Trecho do log preservado: onde está e quando foi apagado:
```

**D. Aviso de suspensão**, a todos os administradores ativos da Conta, no mesmo dia da
[suspensão](#suspensão-de-uma-conta):

```text
Assunto: Acesso da sua Conta no ECRX Caixa suspenso

Em <data e hora>, o acesso da Conta <nome do negócio> ao ECRX Caixa foi suspenso, como os termos de
uso preveem em caso de <uso ilegal do serviço ou ataque ao serviço>.

O que foi observado: <o que aconteceu, sem dados de Clientes ou de funcionários>.

Enquanto durar a suspensão, nenhum usuário da Conta entra no aplicativo. Os dados da Conta continuam
guardados como estavam. O que os aparelhos registraram sem rede continua guardado em cada um e é
enviado quando o mesmo usuário entrar ali de novo, depois que o acesso voltar.

Para esclarecer o que aconteceu ou contestar a suspensão, responda este e-mail.
```

**E. Aviso do reverso**, na mesma conversa:

```text
Assunto: Acesso da sua Conta no ECRX Caixa devolvido

Em <data e hora>, o acesso da Conta <nome do negócio> ao ECRX Caixa foi devolvido. Cada usuário
entra de novo com o próprio e-mail e a própria senha. O que um aparelho registrou sem rede durante a
suspensão é enviado quando o mesmo usuário entrar ali.

<Se for o caso: o que a Conta combinou fazer ou deixar de fazer.>
```

## Pedido de plano e código de ativação

Toda Conta nasce com 14 dias de teste do plano único. O administrador pede o pagamento na tela Plano
do aplicativo, manda o texto do pedido pelo
[WhatsApp do atendimento](#identificação-da-empresa-e-canais-de-atendimento), num botão que já o leva
escrito, e faz o Pix do valor. O pedido sozinho não muda nada: o pagamento só vale com o código, e o código só
sai depois do Pix conferido no extrato.

O tipo do pedido diz que período ele paga. A renovação, pedida no teste, num mês em dia ou nos três
dias úteis de tolerância depois do vencimento, traz no texto o período, que começa no vencimento e
mantém o dia dele. A adesão é o pedido da Conta já só leitura: o texto diz que o período começa no
dia em que o código for aplicado, e esse dia passa a ser o dia do vencimento. A Conta que deve seguir
ativa sem pagar, como a de demonstração, é renovada com um pedido dela e um código gerado aqui, como
qualquer outra.

1. Conferir no extrato o Pix com o valor do pedido, a mensalidade do dia em que ele foi feito.
2. Gerar o código com o id, o plano e o valor do pedido:

   ```bash
   ECRX_CAIXA_PLANO_SECRET=<segredo> node operacao/plano/codigo.mjs <id do pedido> <plano> <valor>
   ```

   O plano vai como no texto (`Completo`) ou como no sistema (`COMPLETO`); o valor, como no texto
   (`"R$ 123,45"`, entre aspas por causa do espaço, ou `123,45`) ou como no sistema (`123.45`). O
   valor é o do pedido que o Pix cobre. O script só calcula: não toca o banco nem a Conta, e o
   mesmo pedido sempre dá o mesmo código.
3. Mandar o código ao administrador pela mesma conversa; ele o aplica na tela Plano.

O código vale para um pedido só, com o plano e o valor gravados nele. Se a Conta pediu de novo
antes de aplicar, o pedido anterior foi substituído e o código dele é recusado: gere o do pedido
mais recente. Aplicar o mesmo código duas vezes não ativa duas vezes.

A aplicação confere o código com o plano e o valor que gravou no pedido, não com os do texto que
chegou pela conversa. Um texto alterado, com um valor menor, leva a um código recusado, e o plano não
muda. Se o administrador disser que o código foi recusado, compare com ele o texto da tela Plano e
o Pix recebido, ou peça um pedido novo, que substitui o anterior, e gere o código dele depois de
conferir o Pix do valor novo.

O segredo é o `ECRX_CAIXA_PLANO_SECRET` da [configuração](#configuração), gerado com ela e guardado
também fora da máquina, com o mantenedor, porque o script precisa dele. Trocá-lo invalida os códigos
ainda não aplicados. Mudar a mensalidade vale para os pedidos seguintes, depois de recriar a
aplicação, e o pedido aberto mantém o valor do dia em que foi feito.

O plano pago vence todo mês no dia da adesão. O administrador vê o aviso sete dias antes. Depois do
vencimento há três dias úteis de tolerância, de segunda a sexta, e no dia seguinte a Conta fica só
leitura até o código do pagamento: não começa venda nem abre caixa, mas fecha o caixa aberto, consulta os
relatórios e mantém o cadastro.

### Desistência e devolução

Nos sete dias seguintes ao primeiro pagamento, a Conta pode desistir, pelo WhatsApp ou pelo e-mail de
atendimento. Os dias contam do Pix, e não do código.

1. Confirme que quem pede é o administrador, pelo telefone do contrato.
2. Em até dois dias úteis do pedido, devolva o valor inteiro por Pix, para a chave de quem pagou. Guarde o
   comprovante com o extrato, pelo prazo fiscal.
3. Siga o [encerramento da Conta](#remoção-de-dados-e-encerramento-da-conta), com os quinze dias contados
   do pedido, e exporte a conversa.

Voltam inteiros, no mesmo prazo e da mesma forma, o Pix em duplicidade, o de valor diferente do pedido e o
que não tem pedido de plano aberto. Depois dos sete dias, o encerramento não devolve parte do mês: a Conta
usa até o fim do período pago, e os quinze dias contam dele. A única devolução proporcional é a da Conta
paga que não aceita uma versão nova dos termos que restrinja os direitos dela.

### Conta parada há noventa dias

A Conta que passa noventa dias em só leitura, sem pagar e sem pedir o encerramento, é encerrada como a
pedido, e a faixa do aplicativo mostra a data ao administrador desde o primeiro dia. Nada na aplicação faz
isso sozinho: uma vez por mês, como root, na pasta `operacao/vps`, veja quem chega à data nos próximos
trinta dias. O início do só leitura é o dia seguinte ao terceiro dia útil depois do vencimento:

```bash
sh compose.sh exec -T banco psql -U postgres -d ecrx_caixa <<'FIM'
with parada as (
  select id, nome_negocio,
         proximo_vencimento + case extract(isodow from proximo_vencimento)::int
           when 3 then 6 when 4 then 6 when 5 then 6 when 6 then 5 else 4 end as so_leitura_desde
  from conta
)
select p.id as conta, p.nome_negocio, p.so_leitura_desde, p.so_leitura_desde + 90 as encerra_em,
       (select u.id from usuario u where u.conta_id = p.id and u.perfil = 'ADMIN' and u.ativo
        order by u.criado_em limit 1) as administrador
from parada p
where p.so_leitura_desde + 90 <= current_date + 30
order by encerra_em;
FIM
```

Passada a data, siga o [encerramento](#remoção-de-dados-e-encerramento-da-conta) em até quinze dias, com o
id do administrador que a consulta mostra: foi ele quem aceitou, nos termos, este encerramento. Antes de
executar, confira de novo no extrato que nenhum Pix chegou.

## Cópia de hora em hora cifrada

A cada hora cheia, em UTC, o timer `ecrx-caixa-copia` roda [`copia-agendada.sh`](vps/copia-agendada.sh),
que roda o perfil `copia` com a imagem da versão no ar. A cópia:

1. lê a conferência: a contagem de linhas de cada tabela e os totais por dia das Vendas concluídas e
   dos movimentos de caixa, em [`copia/conferencia.sql`](copia/conferencia.sql);
2. roda o `pg_dump` direto para o `age`, cifrado para a chave pública do mantenedor. O dump em claro
   nunca chega ao disco, e a máquina não consegue decifrar o que guardou;
3. lê a conferência de novo. Se as duas leituras diferem, houve escrita no meio, e a cópia é
   refeita, até três vezes; depois da terceira, ela falha sem enviar nada;
4. envia `ecrx-caixa-<instante UTC>.dump.age` e, por último,
   `ecrx-caixa-<instante UTC>.conferencia.age`, também cifrada. A cópia só está completa com o
   par.

Depois, o script manda ao vigia o sinal do check da cópia, ou o de falha, que avisa o mantenedor de
que aquela hora ficou sem cópia. O sinal não leva o log da cópia nem nada das Contas. Uma hora perdida
com a máquina desligada fica perdida, e o vigia avisa da falta.

A cópia que começa na hora `ECRX_CAIXA_COPIA_HORA_DIARIA`, 6h UTC (3h no fuso America/Bahia,
dentro da janela), vai para `diaria/` e fica 30 dias; as outras vão para `horaria/` e ficam 3 dias.
Quem apaga é a regra de ciclo de vida do bucket; a cópia não apaga nada.

**O envio só grava nome novo.** Cada cópia é feita de exatamente duas gravações, com
`If-None-Match: *`, sem ler, listar, apagar nem mandar regra de acesso, e a credencial da cópia só
permite isso. Gravar por cima de uma cópia existente é recusado pelo próprio S3, então uma
credencial vazada não destrói as cópias.

Preparação, uma vez:

1. **Chave.** Na máquina do mantenedor, `age-keygen -o ecrx-caixa-copia.txt`, ou pela própria
   imagem da cópia, numa pasta fora do repositório:

   ```bash
   docker build --tag ecrx-caixa-copia:ensaio --file operacao/copia/Dockerfile operacao
   docker run --rm -v "<pasta fora do repositório>:/chave" ecrx-caixa-copia:ensaio \
     age-keygen -o /chave/ecrx-caixa-copia.txt
   ```

   A linha `# public key: age1...` do arquivo vai para `ECRX_CAIXA_COPIA_CHAVE_PUBLICA`. O arquivo
   inteiro é a chave privada: fica num gerenciador de senhas e numa cópia offline, fora da VPS e do
   Git. **Perdida a chave privada, nenhuma cópia pode ser lida, e não há como recuperá-la.**
2. **Bucket.** Um bucket só para as cópias, na região `sa-east-1`, com o bloqueio de acesso público
   e a criptografia padrão do S3, e as regras de ciclo de vida por prefixo:

   ```json
   {
     "Rules": [
       { "ID": "horaria-3-dias", "Status": "Enabled", "Filter": { "Prefix": "horaria/" }, "Expiration": { "Days": 3 } },
       { "ID": "diaria-30-dias", "Status": "Enabled", "Filter": { "Prefix": "diaria/" }, "Expiration": { "Days": 30 } }
     ]
   }
   ```

   Aplicadas com `aws s3api put-bucket-lifecycle-configuration --bucket <bucket>
   --lifecycle-configuration file://ciclo-de-vida.json`. O S3 conta os dias até a meia-noite UTC
   seguinte, então cada cópia fica até um dia além do prazo.
3. **Usuário da cópia.** Um usuário do IAM com uma chave de acesso, que vai em
   `ECRX_CAIXA_COPIA_AWS_*`, e só esta política, que permite gravar e mais nada. A segunda
   permissão deixa iniciar e enviar partes de um upload grande; a conclusão ainda exige
   `If-None-Match`:

   ```json
   {
     "Version": "2012-10-17",
     "Statement": [
       {
         "Sid": "GravaCopiaNovaSemSobrescrever",
         "Effect": "Allow",
         "Action": "s3:PutObject",
         "Resource": "arn:aws:s3:::<bucket>/*",
         "Condition": { "Null": { "s3:if-none-match": "false" } }
       },
       {
         "Sid": "EnviaPartesSemCriarObjeto",
         "Effect": "Allow",
         "Action": "s3:PutObject",
         "Resource": "arn:aws:s3:::<bucket>/*",
         "Condition": { "Bool": { "s3:ObjectCreationOperation": "false" } }
       }
     ]
   }
   ```

4. **Leitura para restaurar.** Outra credencial, só do mantenedor e fora da VPS, com leitura e
   listagem do bucket das cópias e do de remoções:

   ```json
   {
     "Version": "2012-10-17",
     "Statement": [
       { "Effect": "Allow", "Action": "s3:ListBucket", "Resource": ["arn:aws:s3:::<bucket>", "arn:aws:s3:::<bucket de remoções>"] },
       { "Effect": "Allow", "Action": "s3:GetObject", "Resource": ["arn:aws:s3:::<bucket>/*", "arn:aws:s3:::<bucket de remoções>/*"] }
     ]
   }
   ```

**Conferir depois de publicar.** A primeira cópia chega ao bucket na hora cheia seguinte, em
`horaria/`, e a das 6h UTC em `diaria/`. Com a credencial da cópia, gravar de novo o nome de uma cópia
existente tem de ser recusado: com o cabeçalho, o S3 responde que a condição falhou; sem ele, nega o
acesso. À mão, `systemctl start ecrx-caixa-copia.service` roda uma cópia na hora, e
`journalctl -u ecrx-caixa-copia --since -1h` mostra o resultado.

## Restauração

A cópia no S3 é o único backup: a VPS não tem backup do fornecedor em uso. Restauração nunca ensaiada
não prova que a cópia serve, então ela é ensaiada antes da primeira Conta real, pelos dois caminhos
abaixo, e depois **uma vez por mês**, pelo da VPS, anotando data, cópia usada, contagens, totais e
resultado. O registro externo das remoções fica em outro bucket, por 45 dias, mais que a cópia mais
antiga.

Com dado real, a cópia só é restaurada na VPS. O caminho local decifra o banco inteiro num computador
pessoal, fora do alcance das remoções feitas depois, e o volume apagado do Docker Desktop fica num disco
virtual que não encolhe, onde os dados podem seguir legíveis. Ele serve às cópias do
[ensaio](#ensaio-local) e às de Contas de teste.

[`copia/restaurar.sh`](copia/restaurar.sh) busca o par, confere que o banco de destino está vazio,
decifra direto para o `pg_restore`, sem dump em claro no disco, e roda a conferência no banco
restaurado contra a que foi gravada na origem. Antes de liberar acesso, reaplica os registros de
remoção do bucket separado. Uma cópia anterior à coluna `cliente.removido_em` precisa receber as
migrations em ambiente isolado antes dessa reaplicação. Termina com `confere` e código 0, ou com a
diferença e código 1. A credencial de leitura e a chave privada entram só no comando, pelo ambiente e
por `-v`, e nunca ficam na máquina. Para ver as cópias, `rclone lsf s3:<bucket>/diaria/` com a
mesma credencial.

**Num PostgreSQL 17 local**, só sem dado real, o vazio do ensaio, na máquina do mantenedor, com o
[ensaio](#ensaio-local) preparado:

```bash
export ECRX_CAIXA_LEITURA_AWS_ACCESS_KEY_ID=<chave de leitura>
read -rs ECRX_CAIXA_LEITURA_AWS_SECRET_ACCESS_KEY && export ECRX_CAIXA_LEITURA_AWS_SECRET_ACCESS_KEY
ECRX_CAIXA_REMOCOES_DESTINO=s3:<bucket de remoções>/remocoes sh operacao/vps/compose.sh \
  --profile restauracao run --rm -T \
  -e ECRX_CAIXA_RESTAURAR_BANCO=postgresql://restaurado@restaurado:5432/restaurado \
  -v "<arquivo da chave privada>:/chave/chave-privada.txt:ro" \
  restaurar s3:<bucket>/diaria/ecrx-caixa-<instante UTC>
```

**Num banco vazio na própria VPS**, num projeto de compose à parte, na janela, porque ocupa mais
512 MB enquanto roda. O banco desse projeto nasce com o papel `ecrx_caixa` pelo `initdb`, e a
restauração conecta com ele, sem superusuário, como faria na recriação da máquina. Como root, na pasta
`operacao/vps`, com a credencial de leitura exportada como acima e a chave privada copiada só para este
comando:

```bash
sh compose.sh -p ecrx-caixa-restauracao up -d --wait banco
sh compose.sh -p ecrx-caixa-restauracao --profile restauracao run --rm -T --no-deps \
  -v "<arquivo da chave privada>:/chave/chave-privada.txt:ro" \
  restaurar s3:<bucket>/diaria/ecrx-caixa-<instante UTC>
sh compose.sh -p ecrx-caixa-restauracao --profile restauracao down -v
```

Depois, apague a chave privada da máquina.

**Bloqueios feitos sem o registro.** A inativação feita com o registro de remoções fora do ar bloqueia
o Usuário sem gravar registro externo ([Remoção](#remoção-de-dados-e-encerramento-da-conta)), e uma
cópia anterior a ela traz o Usuário ativo. Antes de liberar o acesso ao banco restaurado, antes do
deploy na recriação, reaplique esses bloqueios pelo log da aplicação, que guarda 7 dias. Na VPS, como
root, com o instante da cópia restaurada em UTC:

```bash
journalctl CONTAINER_NAME=ecrx-caixa-app-1 --since '<AAAA-MM-DD HH:MM:SS da cópia> UTC' -o cat \
  | grep 'evento=usuario.bloqueado ' \
  | sed -nE "s/.* conta=([0-9a-f-]{36}) .* alvo=([0-9a-f-]{36}) .*/UPDATE usuario SET ativo = false WHERE conta_id = '\1' AND id = '\2';/p" \
  > bloqueios.sql
cat bloqueios.sql
sh compose.sh exec -T banco psql -U postgres -d ecrx_caixa -v ON_ERROR_STOP=1 < bloqueios.sql
rm bloqueios.sql
```

Confira que o arquivo tem uma linha por bloqueio do período antes de aplicar; um bloqueio concluído
depois já está nos registros externos, e repetir o `UPDATE` não muda nada. O `psql` vai ao banco em que
a cópia foi restaurada: no projeto à parte, com `-p ecrx-caixa-restauracao` depois de `compose.sh`.
A credencial fica, como no bloqueio original, e o ADMIN conclui a inativação na tela Usuários.

**Quando o log não alcança a cópia**, porque ela é de mais de 7 dias atrás ou a máquina se perdeu com o
journald, nada garante que algum Usuário bloqueado depois dela não voltou ativo. Antes de liberar o
acesso, avise o ADMIN de cada Conta restaurada, no mesmo dia, pelo e-mail de atendimento:

> Assunto: confira os usuários da sua Conta
>
> Restauramos os dados da sua Conta a partir da cópia de segurança de <data e hora da cópia>. Se você
> inativou algum usuário depois disso, ele pode ter voltado ativo. Entre no aplicativo, abra Usuários e
> inative de novo quem não deve ter acesso. Vendas e caixas registrados depois da cópia também não estão
> no sistema.

## Recriação da VPS

Para uma máquina nova, quando a atual se perde ou é trocada. O banco volta da cópia mais recente, e a
perda fica no que foi escrito depois dela, no máximo uma hora.

1. Contratar a máquina e repetir os passos 3 a 5 da [primeira publicação](#primeira-publicação), com
   a mesma chave do CI.
2. Preencher a configuração. O segredo dos planos e a mensalidade vêm da cópia guardada pelo
   mantenedor; a senha do banco e a chave dos tokens podem ser as novas geradas, e os usuários
   entram de novo.
3. Restaurar no banco desta máquina, ainda vazio, antes de qualquer deploy, que criaria o schema
   num banco novo. Como root, na pasta `operacao/vps`, com a credencial de leitura exportada como em
   [Restauração](#restauração) e a versão que vai ao ar:

   ```bash
   export ECRX_CAIXA_VERSAO=<SHA do último commit aprovado>
   sh compose.sh --profile restauracao run --rm -T \
     -v "<arquivo da chave privada>:/chave/chave-privada.txt:ro" \
     restaurar s3:<bucket>/horaria/ecrx-caixa-<instante UTC da mais recente>
   /usr/local/sbin/ecrx-caixa-implantar "$ECRX_CAIXA_VERSAO"
   ```

   O banco sobe pela primeira vez com a restauração e cria, no `initdb`, o papel `ecrx_caixa` com
   a senha da configuração nova; a cópia entra nele como esse papel, sem superusuário. O deploy sobe a
   aplicação sobre o banco restaurado e aplica as migrations que a cópia ainda não tem. Entre a
   restauração e o deploy, trate os bloqueios feitos sem o registro de remoções, como em
   [Restauração](#restauração): a máquina perdida leva o journald junto, e então vale o aviso a cada
   ADMIN, a menos que o trecho do log tenha sido preservado fora dela.
4. Apontar o registro A do domínio para o IP novo; o proxy obtém o certificado assim que o domínio
   chegar à máquina.
5. No GitHub, atualizar `VPS_ENDERECO`, `VPS_CHAVE_DO_HOST` e, se a porta do SSH mudou,
   `VPS_PORTA_SSH`.
6. `systemctl start ecrx-caixa-implantar.timer ecrx-caixa-copia.timer ecrx-caixa-vigia.timer ecrx-caixa-recusas.timer ecrx-caixa-erros.timer`,
   e apagar a chave privada da máquina.

No ensaio local, a recriação inteira, num projeto de compose novo com volume vazio, terminou com a
conferência em `confere`, a aplicação de pé em 43 segundos e o login de uma Conta que veio da cópia.

## Remoção de dados e encerramento da Conta

O ADMIN remove Cliente no aplicativo. Se houver dívida ou comanda ABERTA, a operação responde 409;
após quitar ou cancelar a Venda elegível, o pedido pode ser repetido. A inativação de Usuário apaga
a credencial, e o ADMIN pode anonimizar o nome depois. Essas ações gravam antes um registro mínimo
em objetos `remocoes/<conta>/<tipo>/<id>/<instante>.json` num bucket S3 separado do backup, na
região `sa-east-1`. A aplicação recebe `ECRX_CAIXA_REMOCOES_BUCKET` e uma credencial limitada a
gravar nesse bucket. Sem acesso ao registro, a remoção do Cliente e a do nome do Usuário respondem
503 e não removem o dado do banco.

A inativação de Usuário não espera o registro, porque tirar o acesso de quem saiu não pode depender do
S3. Com o registro fora do ar, a linha fica inativa, o token e o login do Usuário são recusados na
requisição seguinte, e a credencial, com o e-mail e o hash da senha, fica até o registro gravar. A
resposta diz que o login ficou, o log registra `evento=usuario.bloqueado` no lugar de
`usuario.inativado`, e a tela Usuários mostra o inativo com o login guardado e o botão Concluir a
inativação, que repete o pedido: com o registro de volta, ele grava o registro, apaga a credencial e
registra `usuario.inativado`; ainda fora, responde 503 sem mudar nada. Sem
`ECRX_CAIXA_REMOCOES_BUCKET`, como numa execução local, toda inativação termina no bloqueio. O
bloqueio não tem registro externo; a [restauração](#restauração) o reaplica pelo log.

O servidor não alcança o aparelho. O que um aparelho guardou, inclusive o cadastro de Clientes, só sai
dele por Apagar os dados deste aparelho, na tela de entrada, ou pela limpeza dos dados do site no
navegador; a tela Usuários lembra disso ao inativar alguém. A edição de um Cliente esvazia, na mesma
transação, o conteúdo dos gestos anteriores dele no registro de sincronização, como a remoção.

O registro serve para a restauração reaplicar as remoções feitas depois da cópia, e a cópia mais
antiga vive até 31 dias. Por isso cada registro fica 45 dias, com folga para uma restauração ou uma
recriação começada no fim da vida da cópia, e depois o próprio bucket o apaga. Enquanto a Conta existe,
a remoção continua visível no banco: o Cliente fica marcado como removido, e o Usuário, inativo, sem
credencial, salvo o bloqueado que ainda espera a conclusão, e, se pedido, sem o nome. Ao criar o bucket, com o bloqueio de acesso público e a
criptografia padrão, como o das cópias, aplique a regra:

```json
{
  "Rules": [
    { "ID": "remocoes-45-dias", "Status": "Enabled", "Filter": { "Prefix": "remocoes/" }, "Expiration": { "Days": 45 } }
  ]
}
```

com `aws s3api put-bucket-lifecycle-configuration --bucket <bucket de remoções>
--lifecycle-configuration file://remocoes-45-dias.json`, e confira com
`aws s3api get-bucket-lifecycle-configuration --bucket <bucket de remoções>`. A aplicação e o
encerramento gravam sob o prefixo `remocoes/`; a restauração reaplica todo registro que encontra, então
o prazo não muda nada nela.

A credencial de `ECRX_CAIXA_REMOCOES_AWS_*`, a da aplicação e do encerramento, é de um usuário do IAM
só com esta política, que permite gravar e mais nada:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    { "Effect": "Allow", "Action": "s3:PutObject", "Resource": "arn:aws:s3:::<bucket de remoções>/*" }
  ]
}
```

Por isso o encerramento envia o registro sem tentar criar o bucket antes e sem ler o objeto depois: com
essa credencial, as duas chamadas seriam recusadas, e o encerramento pararia sem apagar a Conta.

**Pedido de Cliente ou de funcionário que chega ao ECRX Caixa.** Quem decide sobre esses dados é a
Conta, e o ECRX Caixa só age sobre eles por instrução dela: o pedido é encaminhado, nunca atendido
direto. Em até 2 dias úteis:

1. Ache a Conta pelo nome do negócio que a pessoa deu, lido pelo `read`, com os e-mails dos
   administradores ativos dela, como root, na pasta `operacao/vps`:

   ```bash
   read -rp 'Nome do negócio: ' NEGOCIO
   sh compose.sh exec -T banco psql -U postgres -d ecrx_caixa -v negocio="$NEGOCIO" <<'FIM'
   select c.id, c.nome_negocio, cr.email
   from conta c join usuario u on u.conta_id = c.id and u.perfil = 'ADMIN' and u.ativo
   join credencial cr on cr.usuario_id = u.id
   where c.nome_negocio ilike '%' || :'negocio' || '%';
   FIM
   unset NEGOCIO
   ```

2. Encaminhe a cada administrador o pedido como chegou, com o contato que a pessoa deu, e nada mais.
   O ECRX Caixa não consulta nem muda os dados dela para responder.
3. Responda à pessoa que o ECRX Caixa trata esses dados em nome do negócio, que o pedido foi
   encaminhado a ele e que a resposta vem dele. Sem o nome do negócio, pergunte qual é, sem dizer se há
   dado dela em alguma Conta.

O pedido, o encaminhamento e a resposta ficam no e-mail de atendimento cinco anos depois da resposta,
como prova de que foram atendidos no prazo, e depois são apagados. O pedido do administrador sobre o
cadastro da Conta ou o dele não é encaminhado: quem decide sobre esse cadastro é o ECRX Caixa.

**Pedido do administrador ao ECRX Caixa.** O cadastro da Conta (o nome e o tipo do negócio, o plano)
e o do administrador (o nome, o e-mail de entrada, o perfil, se recebe cada resumo por e-mail, as semanas
em que o recebeu, os aceites dos termos, os pedidos de plano e os eventos de segurança dele) são do ECRX Caixa, que atende o pedido direto. Os prazos são os do
agente de pequeno porte, em dobro.

- **Correção.** O administrador corrige sozinho, no aplicativo: o nome dele e o de cada Usuário, na tela
  Usuários; o nome do negócio, na tela Configuração; e o próprio e-mail de entrada, na tela Minha conta, com
  a senha atual. Cada funcionário troca o próprio e-mail na tela Minha conta. Responda com o caminho; não
  corrija por SQL, que pula as regras da aplicação. O administrador que não consegue entrar volta pela
  redefinição de [Conta comprometida](#conta-comprometida-ou-administrador-sem-acesso) e então corrige.
- **Confirmação e acesso.** A resposta é sempre a declaração completa, em até 15 dias do pedido, que
  cobre também a confirmação simples:
  1. Confirme quem pede por um canal que você já conhecia, como o telefone do contrato. O e-mail que
     escreveu pode não ser do administrador, e a resposta leva os dados dele.
  2. Na VPS, como root, na pasta `operacao/vps`, com o e-mail lido pelo `read`. As consultas só leem:

     ```bash
     read -rp 'E-mail do administrador: ' EMAIL
     sh compose.sh exec -T banco psql -U postgres -d ecrx_caixa -v email="$EMAIL" <<'FIM'
     \x on
     select c.id as conta, c.nome_negocio, c.tipo_negocio, c.plano, c.proximo_vencimento,
            c.criado_em as conta_criada_em, u.id as usuario, u.nome, u.perfil, u.ativo,
            u.criado_em as usuario_criado_em, u.recebe_resumo, u.recebe_resumo_semanal, cr.email,
            cr.senha_provisoria, cr.criado_em as credencial_criada_em
     from credencial cr
     join usuario u on u.id = cr.usuario_id
     join conta c on c.id = cr.conta_id
     where lower(cr.email) = lower(:'email');
     \x off
     select a.versao, a.aceito_em
     from aceite_dos_termos a join credencial cr on cr.usuario_id = a.aceito_por
     where lower(cr.email) = lower(:'email') order by a.aceito_em;
     select p.tipo, p.plano, p.valor, p.situacao, p.criado_em, p.aplicado_em
     from pedido_de_plano p join credencial cr on cr.usuario_id = p.criado_por
     where lower(cr.email) = lower(:'email') order by p.criado_em;
     select e.semana, e.enviado_em
     from envio_do_resumo_semanal e join credencial cr on cr.usuario_id = e.usuario_id
     where lower(cr.email) = lower(:'email') order by e.semana;
     FIM
     unset EMAIL
     ```

     A senha não sai: o banco guarda só o resumo dela, que não entra na declaração.
  3. Os eventos de segurança dos últimos 7 dias em que ele agiu ou foi o alvo, pelo id do Usuário que a
     consulta mostrou:

     ```bash
     journalctl CONTAINER_NAME=ecrx-caixa-app-1 --since -7d | grep -E '(usuario|alvo)=<uuid do Usuário>'
     ```

  4. Escreva a declaração do e-mail de atendimento ao e-mail de entrada que a consulta mostrou, e só a
     ele: os dados das consultas; de onde veio cada um (o cadastro da Conta pelo ECRX Caixa, o
     resto pelo próprio administrador no aplicativo, os eventos pela aplicação); para que servem, a base
     e por quanto tempo ficam, como no aviso de privacidade; e com quem são compartilhados, que é a
     hospedagem e a cópia no Brasil.
- **Eliminação.** O cadastro do administrador sai com o encerramento da Conta, abaixo, ou, se ele não é
  o último administrador, pela inativação por outro administrador, que apaga a credencial e pode remover
  o nome.
- **Portabilidade.** Não há exportação dos dados enquanto a ANPD não regulamentar a portabilidade.
  Responda isso, e que os relatórios e os comprovantes do aplicativo ficam à disposição para ele guardar
  o que quiser.

O pedido e a resposta ficam no e-mail de atendimento cinco anos depois da resposta, como os outros
pedidos de titular.

O ADMIN pede encerramento pelo e-mail de atendimento, publicado no aviso de privacidade. Antes de
executar, confira a identidade e o vínculo do ADMIN com a Conta e anote a data do pedido para cumprir o
prazo de quinze dias. Com um mês pago em curso, a Conta continua com acesso até o fim dele, e os quinze dias
contam desse fim; no teste e no só leitura, contam do pedido. Responda ao ADMIN que, em cada aparelho da Conta, cada usuário entre com rede, espere o envio do
que registrou sem rede e saia, e que então alguém toque em Apagar os dados deste aparelho, na tela de
entrada, e em Apagar os dados, na página que se abre: o aparelho guarda o cadastro, com nome e contato
dos Clientes, e o ECRX Caixa não o alcança. O link continua na tela de entrada depois do
encerramento, mas o que não tiver sido enviado até lá se perde. Na hora de executar, pare a aplicação para impedir novas escritas, com
`sh compose.sh stop app`. Retire de
`/etc/ecrx-caixa/efi.env` todas as linhas da Conta, que começam por
`ECRX_CAIXA_EFI_<UUID_DA_CONTA_SEM_HIFENS>_`, e apague o certificado dela em
`/etc/ecrx-caixa/efi/`; se ela recebia pelo Inter, retire de `/etc/ecrx-caixa/inter.env` as que
começam por `ECRX_CAIXA_INTER_<UUID_DA_CONTA_SEM_HIFENS>_` e apague o certificado e a chave dela em
`/etc/ecrx-caixa/inter/`. Confira que nenhuma linha com esses prefixos restou e guarde a evidência
dessa conferência fora do banco a apagar. O pedido, a data e a evidência ficam guardados no Brasil por
cinco anos depois do encerramento, como prova de que ele foi pedido e feito no prazo, e depois são
apagados; o registro do encerramento no bucket de remoções segue os 45 dias dos outros.

Depois, como root, na pasta `operacao/vps`:

```bash
ECRX_CAIXA_SEGREDOS_REMOVIDOS=sim sh compose.sh --profile exclusao run --rm -T \
  encerrar <uuid da Conta> <uuid do ADMIN>
sh compose.sh up -d --wait app
```

A confirmação `ECRX_CAIXA_SEGREDOS_REMOVIDOS=sim` vai só no comando, depois da conferência. O
script verifica se o solicitante é ADMIN ativo da Conta, grava o registro externo com a credencial
de gravação do bucket de remoções, apaga em uma transação as linhas da Conta e confere que ela não
existe mais. A Conta de outro tenant continua. Uma falha depois do registro externo exige investigar
antes de reabrir o serviço; uma restauração reaplica o encerramento. O ensaio local usa o mesmo
serviço e o volume `remocoes`, separado de `copias`. A restauração precisa de leitura nos dois
destinos.

Exporte a conversa do WhatsApp com o administrador para o e-mail de atendimento e apague-a do aparelho,
como em [Identificação da empresa e canais](#identificação-da-empresa-e-canais-de-atendimento), e apague o
telefone do contrato.

Por fim, o histórico do shell. Os comandos deste documento leem o e-mail e o nome do negócio pelo
`read`, mas um deles pode ter sido digitado à mão. Como root, com os dois lidos da mesma forma:

```bash
read -rp 'E-mail do administrador: ' EMAIL
read -rp 'Nome do negócio: ' NEGOCIO
for historico in /root/.bash_history /home/*/.bash_history; do
  [ -f "$historico" ] || continue
  if grep -qiF -e "$EMAIL" -e "$NEGOCIO" "$historico"; then
    grep -viF -e "$EMAIL" -e "$NEGOCIO" "$historico" > /root/historico.tmp
    cat /root/historico.tmp > "$historico" && rm /root/historico.tmp
    echo "linhas apagadas de $historico"
  fi
done
unset EMAIL NEGOCIO
```

A busca é por texto, sem expressão regular, e sem diferença entre maiúscula e minúscula; um nome de
negócio curto pode levar junto linhas que não são dele, o que no histórico não faz falta.

O encerramento não toca nos [registros de acesso](#registros-de-acesso): os da Conta que ainda estão nos
6 meses ficam, porque a guarda é obrigação legal, e expiram sozinhos.

## Registros de acesso

O Marco Civil da Internet (art. 15) manda a empresa que explora a aplicação guardar por 6 meses o
registro de cada uso, sob sigilo, e só entregá-lo por ordem judicial; o Decreto 8.771/2016 pede, nessa
guarda, acesso restrito, autenticação de quem acessa, um inventário dos acessos e cifra (art. 13), e põe
a porta lógica de origem junto do IP (art. 15-A). A aplicação escreve uma linha por requisição
autenticada e por login certo:

```
instante=2026-11-28T23:15:02.123Z conta=<id> usuario=<id> origem=203.0.113.7 porta=51234
```

O instante é UTC. Sem nome, e-mail nem caminho; o 401, o 403 e o pedido sem token não entram, e ficam
nos [eventos de segurança](#a-vps). A porta é a que o proxy escreve no `X-Ecrx-Caixa-Porta-De-Origem`
([Borda](#borda)), aceita só quando a conexão vem de proxy confiável.

**Ligada pelo compose,** na versão dos termos e do aviso que trouxe a empresa: antes dela o aviso dizia que
os registros duravam 7 dias, e guardar 6 meses iria contra a transparência que a LGPD pede. Sem
`ECRX_CAIXA_REGISTRO_DE_ACESSO_DIRETORIO`, como numa execução na máquina, a aplicação não escreve nada e diz
`registro_de_acesso.desligado` no log ao subir. Na máquina preparada antes dela:

1. Antes de esse commit chegar à VPS, rode o [preparo](vps/preparar.sh) de novo: ele cria
   `/var/log/ecrx-caixa/acessos`, só do usuário da aplicação, carrega a regra do auditd e liga o timer.
   Sem a pasta, o Docker a criaria como do root, a aplicação não poderia escrever e não subiria.
2. O commit muda o compose, então vai ao ar só na janela da madrugada.
3. Depois do deploy, confira que o log diz `registro_de_acesso.ligado`, faça uma requisição de um
   aparelho cujo IP você conhece e veja a linha, com o IP e uma porta:
   `tail -n 3 /var/log/ecrx-caixa/acessos/acessos-$(date -u +%F).log`. Essa leitura entra no auditd.

**Arquivos.** Um por dia UTC, `acessos-AAAA-MM-DD.log`, criado 0600, na pasta 0700 do usuário 10001.
Às 00:30 UTC, o `ecrx-caixa-acessos.timer` roda o serviço `acessos`, que comprime cada dia anterior ao
de hoje, cifra para a chave pública das cópias (`acessos-AAAA-MM-DD.log.gz.age`) e apaga o claro; só o dia
corrente fica em claro na máquina. O mesmo serviço apaga o dia que passou de 184 dias, o maior período de
6 meses do calendário: nenhum dia sai antes dos 6 meses, nem fica mais de 3 dias além deles. A pasta fica
fora do journald e das cópias; se a VPS se perder, os registros se perdem com ela. A falha do timer fica
em `systemctl status ecrx-caixa-acessos` e no journald, e o dia que não fechou continua em claro até a
execução seguinte. Para conferir: `ls -l /var/log/ecrx-caixa/acessos`, com `journalctl -u
ecrx-caixa-acessos --since -2d`.

Cada linha tem uns 160 bytes. Um balcão movimentado faz algumas centenas de requisições por aparelho
por dia; parado, com a tela à vista, o aplicativo pergunta a identidade de hora em hora. Comprimido, um
mês de dezenas de Contas cabe em poucas dezenas de MB.

**Quem lê.** Só o root, alcançado por SSH com chave e sudo com a senha do administrador. Toda leitura,
escrita ou troca de atributo na pasta por quem entrou na máquina vai ao auditd, com o momento, o login
de origem e o arquivo: `ausearch -k ecrx-caixa-acessos -i`. Os registros não entram em investigação de
incidente nem respondem a pedido de ninguém sem ordem judicial: a base deles é a obrigação legal.

**Ordem judicial.** O único caminho de leitura é [`vps/consultar-acessos.sh`](vps/consultar-acessos.sh).
Ele pede o motivo, o número do processo ou da ordem, e grava no inventário
`/var/log/ecrx-caixa/inventario-dos-acessos.log` o início, quem rodou, o fim, a duração, os arquivos
lidos e quantas linhas saíram; depois decifra só os dias pedidos, com a chave privada das cópias copiada
para a máquina só para o comando, filtra por Conta, Usuário ou IP, se pedido, e grava um CSV
(`instante,conta,usuario,ip,porta`) cifrado para a chave pública das cópias. Como root, na pasta
`operacao/vps`:

```bash
sh consultar-acessos.sh <primeiro dia> <último dia> <arquivo da chave privada> \
  /home/<administrador>/consulta-$(date -u +%Y%m%dT%H%MZ).csv.age [conta=<id> | usuario=<id> | origem=<IP>]
chown <administrador> /home/<administrador>/consulta-*.csv.age
```

Os dias vão em `AAAA-MM-DD`, em UTC: a ordem que fala no horário de Brasília pede o dia seguinte também.
Apague a chave privada da máquina. Do seu computador, `scp -P <porta do SSH>
<administrador>@<VPS>:consulta-*.csv.age .`, depois `rm` dele na VPS, e `age -d -i <arquivo da chave
privada> <arquivo>` para ler. Entregue só o que a ordem pede, e guarde a ordem e o que foi entregue com
as provas, por 5 anos. O inventário também fica 5 anos: na revisão anual, as linhas mais velhas que isso
saem do arquivo.

**Guarda cautelar.** A autoridade policial ou administrativa ou o Ministério Público podem pedir que
registros fiquem guardados além dos 6 meses (art. 15, § 2º). O pedido é sigiloso e perde a eficácia se
a autorização judicial não for pedida em 60 dias ou for negada (art. 13, §§ 3º e 4º, a que o art. 15
remete); a entrega continua dependendo de ordem judicial. Mova os dias pedidos para `preservados/`, que
o timer não expira, anote o pedido com as provas e apague os preservados quando o pedido acabar:

```bash
install -d -m 700 -o 10001 -g 10001 /var/log/ecrx-caixa/acessos/preservados
mv /var/log/ecrx-caixa/acessos/acessos-<AAAA-MM-DD>.log.gz.age /var/log/ecrx-caixa/acessos/preservados/
```

A consulta lê os preservados junto.

## Vigia

Cinco checks no Healthchecks.io, plano gratuito, com aviso por e-mail ao mantenedor quando um sinal
esperado não chega ou quando chega o de falha:

| Check | Período | Tolerância | Quem manda o sinal |
|---|---|---|---|
| cópia | 1 hora | 30 minutos | [`copia-agendada.sh`](vps/copia-agendada.sh), depois de cada cópia: o sinal, ou o de falha |
| máquina | 5 minutos | 10 minutos | [`vigia.sh`](vps/vigia.sh), depois de conferir a aplicação pelo domínio, passando pelo proxy e pelo certificado |
| recusas | 5 minutos | 10 minutos | [`vigia-de-recusas.sh`](vps/vigia-de-recusas.sh), depois de contar as recusas dos últimos 5 minutos no log da aplicação: o sinal, ou o de falha acima de 50 |
| erros | 5 minutos | 10 minutos | [`vigia-de-erros.sh`](vps/vigia-de-erros.sh), depois de contar as linhas em ERROR dos últimos 5 minutos no log da aplicação: o sinal, ou o de falha a partir de uma |
| deploy | 1 dia | 1 hora | [`implantar-agendado.sh`](vps/implantar-agendado.sh), depois do deploy da madrugada: o sinal, inclusive quando o commit já estava no ar, ou o de falha |

O endereço de sinal de cada check vai na [configuração](#configuração). O sinal é um GET sem corpo, só
com o endereço do check: nenhum log e nada das Contas sai da máquina por ele. Cobrem a hora sem cópia,
a máquina ou a rede fora do ar, a aplicação parada ou travada, o certificado vencido, a rajada de
recusas, o erro da aplicação ou do aplicativo, e o deploy da madrugada recusado, que não ficou saudável ou que não rodou. O deploy pelo botão
que falha aparece no CI, que fica vermelho, e o GitHub avisa por e-mail.

**O alerta de recusas** conta os [eventos de segurança](#a-vps) de login recusado, troca recusada da
senha, do e-mail ou da chave Pix, token recusado, acesso recusado por perfil ou pela senha provisória, aviso Pix recusado e código de plano recusado. Uma origem sozinha não passa
de 30 falhas de login na janela da contenção; acima de 50 em 5 minutos é força bruta distribuída, ou
enxurrada de token falso, de aviso Pix ou de código de plano, que nada limita. O código de plano tem
80 bits e não se adivinha; a enxurrada dele indica um acesso de administrador nas mãos erradas ou um
defeito. Uma Conta suspensa cujos aparelhos continuam
pedindo também entra na contagem, com o motivo `conta_suspensa`. Com o aviso, a origem e a Conta atacada
estão no log, e uma origem pode ser bloqueada como em [Incidente de segurança](#incidente-de-segurança):

```bash
journalctl CONTAINER_NAME=ecrx-caixa-app-1 --since -30min | grep -E ' evento=[a-z_.]*recusad' \
  | grep -oE 'origem=[^ ]+' | sort | uniq -c | sort -rn | head
```

**O alerta de erros** conta as linhas em ERROR do log da aplicação: o erro inesperado, que responde 500 e
sai com a pilha sem as mensagens; toda resposta 5xx, numa linha com o status, o método e o caminho, como a
indisponibilidade do Pix ou do registro de remoções; a recusa inesperada de um gesto do lote, que responde
200; e o erro que o aplicativo relata, com o tipo, o arquivo, a linha e a coluna do código dele, a tela e a
versão. Nenhuma dessas linhas leva Conta, usuário, origem nem a mensagem do erro. Um erro só já manda o
sinal de falha, e o check volta com o sinal normal dos 5 minutos seguintes sem erro: cada erro rende o
e-mail da queda e o da volta. A saúde da instância fica de fora, para a troca da aplicação não virar
alerta. Com o aviso, as linhas e a pilha estão no log:

```bash
journalctl CONTAINER_NAME=ecrx-caixa-app-1 --since -30min | grep -A 30 -E ' ERROR '
```

O erro do aplicativo aponta o arquivo do build publicado, com a linha e a coluna do código minificado, e a
versão diz o commit dele. Para achar o trecho no código, construa o mesmo commit com mapa de fontes
(`npx vite build --sourcemap` em `frontend/`, numa cópia) e procure a posição no `.map` do arquivo citado.

Sem conseguir ler o log, os dois scripts não mandam sinal nenhum, e o check só cai depois da tolerância: a
troca da aplicação no deploy não vira alerta. Numa configuração gerada antes de um dos alertas ou do deploy
da madrugada, as linhas `ECRX_CAIXA_VIGIA_RECUSAS=`, `ECRX_CAIXA_VIGIA_ERROS=` e `ECRX_CAIXA_VIGIA_DEPLOY=`
entram à mão, porque o gerador nunca sobrescreve o arquivo.

**Numa VPS preparada antes do alerta de erros,** o deploy atualiza o repositório, mas as unidades do
systemd só são copiadas pelo preparo. Depois do deploy que traz o alerta: criar no Healthchecks.io o check
erros (5 minutos, tolerância de 10), pôr o endereço dele em `ECRX_CAIXA_VIGIA_ERROS=` na configuração, e
então

```bash
install -m 644 /opt/ecrx-caixa/repositorio/operacao/vps/systemd/ecrx-caixa-erros.service \
    /opt/ecrx-caixa/repositorio/operacao/vps/systemd/ecrx-caixa-erros.timer /etc/systemd/system/
systemctl daemon-reload && systemctl enable --now ecrx-caixa-erros.timer
```

## Ensaio local

A produção em miniatura, na máquina do mantenedor, pelo mesmo [`compose.yaml`](vps/compose.yaml) da
VPS, com [`ensaio/compose.yaml`](ensaio/compose.yaml) por cima, e pelos mesmos scripts. O que muda: as
imagens são construídas deste checkout; a CPU é dividida com soma de uma (aplicação 0,6, banco 0,3,
proxy 0,1), o pior caso de a vCPU da VPS ser disputada; o proxy atende em 18080 e 18443, com o domínio
`localhost` e uma autoridade local dele; as cópias e as remoções vão para volumes do Docker no lugar do
S3; há um PostgreSQL vazio para a restauração; e os [registros de acesso](#registros-de-acesso) vão para
um volume do Docker. Comandos a partir da raiz do repositório; no Git Bash
do Windows, os caminhos no formato `C:/...`:

```bash
# Configuração e estado do ensaio, em pastas fora do repositório.
export ECRX_CAIXA_CONFIGURACAO=<pasta>/configuracao ECRX_CAIXA_ESTADO=<pasta>/estado
export ECRX_CAIXA_COMPOSE_ADICIONAL="$(pwd -W 2>/dev/null || pwd)/operacao/ensaio/compose.yaml"
sh operacao/vps/criar-configuracao.sh "$ECRX_CAIXA_CONFIGURACAO"
mkdir -p "$ECRX_CAIXA_ESTADO" && echo ECRX_CAIXA_VERSAO=ensaio > "$ECRX_CAIXA_ESTADO/versao.env"
# No arquivo gerado: ECRX_CAIXA_DOMINIO=localhost, a mensalidade (20.00),
# ECRX_CAIXA_COPIA_DESTINO=/copias/horaria, ECRX_CAIXA_COPIA_DESTINO_DIARIA=/copias/diaria,
# ECRX_CAIXA_REMOCOES_DESTINO=/remocoes e, para a cópia agendada, endereços de um vigia local.

# Proxy, aplicação e banco, em https://localhost:18443, depois das migrations e do healthcheck; e a
# raiz da autoridade local do proxy, para o Node e o curl confiarem nela.
sh operacao/vps/compose.sh up -d --build --wait proxy app banco
sh operacao/vps/compose.sh cp proxy:/data/caddy/pki/authorities/local/root.crt <pasta>/proxy-raiz.crt

# Uma Conta por execução; para a carga, três, com a mesma senha. Cada uma pede o plano completo na
# tela Plano, e o código sai do script com o segredo da configuração do ensaio.
ECRX_CAIXA_SEED_NOME_NEGOCIO="Loja da Esquina" ECRX_CAIXA_SEED_EMAIL=<e-mail> \
ECRX_CAIXA_SEED_SENHA=<senha> sh operacao/vps/compose.sh --profile seed run --rm seed

# Carga, e a memória dos contêineres depois dela.
NODE_EXTRA_CA_CERTS=<pasta>/proxy-raiz.crt CARGA_URL=https://localhost:18443 \
  CARGA_EMAILS=<e-mail 1>,<e-mail 2>,<e-mail 3> CARGA_SENHA=<senha> node operacao/carga/carga.mjs
for c in app banco proxy; do docker exec ecrx-caixa-ensaio-$c-1 cat /sys/fs/cgroup/memory.peak; done
docker inspect -f '{{.RestartCount}} reinícios, OOMKilled={{.State.OOMKilled}}' ecrx-caixa-ensaio-app-1

# A troca da aplicação, como no deploy, para ver a espera do proxy.
sh operacao/vps/compose.sh up -d --force-recreate --no-deps --wait app

# Cópia para a pasta horaria, com um par de chaves só do ensaio, gerado como na preparação e com a
# chave pública na configuração; com a hora diária igual à hora UTC de agora, vai para a diaria.
sh operacao/vps/compose.sh --profile copia build copia
sh operacao/vps/copia-agendada.sh
ECRX_CAIXA_COPIA_HORA_DIARIA=<hora UTC de agora, sem zero à esquerda> sh operacao/vps/copia-agendada.sh

# Registros de acesso, num volume: o fechamento dos dias e uma consulta, com o mesmo
# par de chaves da cópia e o inventário numa pasta fora do repositório.
sh operacao/vps/compose.sh --profile acessos run --rm -T acessos
ECRX_CAIXA_ACESSOS_INVENTARIO=<pasta>/inventario.log sh operacao/vps/consultar-acessos.sh \
  <primeiro dia> <último dia> "<arquivo da chave privada>" <pasta>/consulta.csv.age

# Restauração de uma cópia no PostgreSQL vazio.
sh operacao/vps/compose.sh --profile restauracao run --rm -T \
  -e ECRX_CAIXA_RESTAURAR_BANCO=postgresql://restaurado@restaurado:5432/restaurado \
  -v "<arquivo da chave privada>:/chave/chave-privada.txt:ro" restaurar /copias/diaria/ecrx-caixa-<instante UTC>

# Fim: contêineres e volumes do ensaio.
sh operacao/vps/compose.sh --profile seed --profile redefinir-senha --profile suspender-conta --profile reativar-conta --profile copia --profile acessos --profile restauracao --profile exclusao down -v
```

No Git Bash do Windows, o `curl` do sistema confere a revogação do certificado, que a autoridade local
do proxy não publica: use `--ssl-no-revoke` junto de `--cacert`.

**O aviso Pix no ensaio.** O subdomínio do aviso fica no padrão, `webhook-pix.localhost`, na mesma porta
18443, separado do aplicativo pelo nome pedido no TLS. Com as intermediárias reais, `openssl s_client
-servername webhook-pix.localhost` lista as duas da Efí como autoridades aceitas, e o nome `localhost`
não pede certificado nenhum. Para mandar um aviso com certificado, monte no proxy, por um arquivo por
cima do ensaio, uma pasta com duas intermediárias de uma autoridade de teste, com os nomes de
[`vps/efi/`](vps/efi), e dê à Conta do seed um par de webhook em `efi.env`, recriando a aplicação. No
ensaio de 2026-11-14, com uma raiz de teste, as duas intermediárias confiadas e uma terceira sob a mesma
raiz: o certificado de cada intermediária confiada passou, com 204 para `{}` e para um `txid`
desconhecido; sem certificado, com o da terceira intermediária mandando a cadeia e com um emitido pela
raiz, o proxy recusou no TLS; o segredo errado deu 403 com `motivo=hmac`; o domínio do aplicativo com o
cabeçalho forjado deu 403 com `motivo=sem_certificado`, e deu 204 quando a linha que apaga o cabeçalho
foi tirada do Caddyfile; o subdomínio respondeu 404 fora do aviso, e o nome `localhost` no TLS com o
Host do aviso, 421. O identificador e o segredo não apareceram no log.

**O limite de conexões no ensaio.** Ele é da máquina, não do compose: no ensaio, carrega-se a mesma tabela
na máquina virtual do Docker Desktop, onde ela some quando o Docker reinicia. O encaminhador de portas do
Windows entrega a conexão lá dentro por um processo local, que não passa pela cadeia de encaminhamento;
quem passa por ela, como uma origem de fora, é um cliente noutra rede do Docker que chega à porta
publicada pelo gateway dessa rede, com o nome `localhost` no TLS. O Docker isola as redes entre si, e no
ensaio uma regra de aceite na cadeia `DOCKER-USER` libera a do cliente. Cada contêiner nela é uma origem.
Dentro do proxy, todas aparecem com o gateway da rede do ensaio, porque o Docker mascara a saída; o
limite conta antes disso, pelo endereço do cliente.

```bash
# A tabela, com o nftables do AlmaLinux 9, a mesma versão da VPS; para tirar, nft delete table no lugar do -f.
docker run --rm --privileged --net=host -v "$(pwd -W)/operacao/vps/limite-de-conexoes.nft:/limite.nft:ro" \
  almalinux:9 sh -c 'dnf -y -q install nftables && nft -f /limite.nft'

# Uma rede para os clientes, liberada até a porta publicada, e o gateway que eles usam como destino.
docker network create ensaio-clientes
ponte=br-$(docker network inspect ensaio-clientes -f '{{.Id}}' | cut -c1-12)
docker run --rm --privileged --pid=host alpine:3 nsenter -t 1 -m -n -- iptables -I DOCKER-USER -i "$ponte" -j ACCEPT
docker network inspect ensaio-clientes -f '{{(index .IPAM.Config 0).Gateway}}'
```

A carga atrás de um endereço só roda num contêiner dessa rede, com o Node do estágio de build da imagem
(`docker build --target build`, em `/build/frontend/node/node`), um `/etc/hosts` montado que aponta
`localhost` para o gateway, `CARGA_URL=https://localhost:18443` e a raiz do proxy em
`NODE_EXTRA_CA_CERTS`.

## Carga de correção

[`carga/carga.mjs`](carga/carga.mjs), com Node 20 ou mais novo e sem dependência. Em três Contas, em
paralelo: abre o caixa, faz 100 Vendas com rede (dinheiro com troco, cartão e fiado, em rodízio), uma
sangria e um lote de 100 gestos registrados sem rede, 25 Vendas de 4 gestos, enviado duas vezes.
Depois confere a lista de Vendas do caixa e o relatório do dia contra o que fez, e fecha o caixa com
o valor esperado que calculou.

Passa com nenhuma resposta 5xx, nenhuma Venda perdida nem duplicada, inclusive no reenvio do lote,
e a lista, o relatório e o fechamento batendo com os totais da carga; o reinício da instância durante
a carga se confere à parte, como acima. A latência sai como linha de base, p50 e p95 por rota, sem
meta.

Roda contra a instalação publicada antes da primeira Conta real, em Contas de teste criadas pelo
seed, e de novo depois de qualquer troca de plano da VPS ou de parâmetro da JVM. Cada e-mail é o
administrador de uma Conta, todos com a mesma senha, e o caixa dele precisa estar fechado. A Conta
precisa do plano completo ativado pelo [pedido de plano](#pedido-de-plano-e-código-de-ativação),
porque a carga confere o relatório do dia e usa o estoque quando ele está ligado; sem o recurso, ela
para antes de começar.
