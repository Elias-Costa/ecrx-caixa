# Imagem do job da cópia de hora em hora e da restauração: o cliente do PostgreSQL na mesma versão
# maior do servidor, o age para cifrar e o rclone para enviar e buscar.
#
# A base fica presa pelo mesmo digest da imagem do banco da VPS, para o pg_dump ser o do servidor; a
# troca vem do Dependabot, uma vez por mês, nos dois arquivos juntos.
FROM postgres:17-alpine@sha256:d3244e8ce3f165ee3c93d9c4a4b1d0fe48b3a89e2287b717fdcbbde92d405065
# Liga a imagem publicada a este repositório no registro, e é por ele que o deploy acha as versões
# antigas para apagar.
LABEL org.opencontainers.image.source=https://github.com/Elias-Costa/ecrx-caixa

# O gosu vem da imagem base só para o ponto de entrada dela, que esta imagem desliga, e nenhum
# script daqui o chama. Apagado, ele não traz para cá os avisos de segurança da versão do Go com que
# foi compilado; se a base o puser em outro caminho, a verificação de dependências volta a acusá-lo.
RUN apk add --no-cache age rclone jq && rm -f /usr/local/bin/gosu

# O destino do rclone é configurado só por variáveis (RCLONE_CONFIG_<NOME>_*). Vazio, este caminho
# diz ao rclone que não há arquivo de configuração, e o log do job não abre com o aviso de que ele
# falta.
ENV RCLONE_CONFIG=""

COPY copia/copia.sh copia/restaurar.sh copia/reaplicar-remocoes.sh /copia/
COPY copia/reaplicar-cliente.sql copia/reaplicar-usuario.sql copia/reaplicar-nome-usuario.sql /copia/
COPY copia/conferencia.sql /copia/
COPY exclusao/apagar-conta.sql exclusao/encerrar-conta.sh /exclusao/
# O fechamento dos dias do registro de acesso e a leitura dele para a consulta: a mesma imagem, porque
# os dois precisam do age.
COPY acessos/fechar-dias.sh acessos/ler-dias.sh /registro-de-acesso/

# Pontos de montagem para os dois destinos locais do ensaio. Na hospedagem o destino é externo.
# Um volume novo herda o dono da pasta da imagem, que precisa aceitar a escrita do usuário do job.
RUN mkdir /copias /remocoes && chown postgres:postgres /copias /remocoes
# O da pasta dos registros de acesso é do usuário da aplicação, que os escreve, e só dele; o serviço
# que fecha os dias roda como ele.
RUN mkdir /acessos && chown 10001:10001 /acessos && chmod 700 /acessos

# Não precisa de root, e o usuário postgres já existe na imagem.
USER postgres
WORKDIR /tmp

# Sem o ponto de entrada da imagem, que inicializaria um servidor. Os scripts rodam pelo sh porque
# o bit de execução não sobrevive a todo checkout.
ENTRYPOINT []
CMD ["sh", "/copia/copia.sh"]
