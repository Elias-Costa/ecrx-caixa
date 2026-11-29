#!/bin/sh
# Preparo de uma VPS nova com AlmaLinux 9, como root, uma vez: atualização automática de segurança,
# firewall, SSH só por chave, swap, logs com prazo, Docker, o usuário do deploy, o repositório, o limite
# de conexões por origem, a pasta dos registros de acesso, com o registro de quem a lê, e as tarefas
# agendadas. Os segredos não passam por aqui: o arquivo de
# configuração sai vazio do criar-configuracao.sh e é preenchido à mão depois. Rodar de novo refaz
# cada passo sem duplicar nada.
#
# Uso, depois de criar o usuário administrador com a chave SSH dele e de copiar para a máquina a
# chave pública do CI:
#   sh preparar.sh <usuário administrador> <arquivo da chave pública do CI>
set -eu

ADMIN=${1:?informe o usuário administrador, que entra por SSH com chave}
CHAVE_DO_CI=${2:?informe o arquivo com a chave pública do CI}
FONTE=https://github.com/Elias-Costa/ecrx-caixa.git
REPOSITORIO=/opt/ecrx-caixa/repositorio
ESTADO=/var/lib/ecrx-caixa
CONFIGURACAO=/etc/ecrx-caixa
IMPLANTAR=/usr/local/sbin/ecrx-caixa-implantar
IMPLANTAR_AGENDADO=/usr/local/sbin/ecrx-caixa-implantar-agendado
# O usuário da imagem da aplicação, fixo no Dockerfile: é ele que lê os certificados Pix montados.
UID_DA_APLICACAO=10001

passo() {
    echo "==> $1"
}

if [ "$(id -u)" -ne 0 ]; then
    echo "Rode como root." >&2
    exit 1
fi
if ! grep -q '^ID="almalinux"' /etc/os-release || ! grep -q '^VERSION_ID="9' /etc/os-release; then
    echo "Este preparo é para o AlmaLinux 9." >&2
    exit 1
fi

passo "Administrador com chave, antes de o SSH recusar senha e root"
if ! id "$ADMIN" >/dev/null 2>&1; then
    echo "Crie o usuário $ADMIN, com senha e com a sua chave SSH, antes do preparo." >&2
    exit 1
fi
casa=$(getent passwd "$ADMIN" | cut -d: -f6)
if [ ! -s "$casa/.ssh/authorized_keys" ]; then
    echo "Sem chave em $casa/.ssh/authorized_keys: com o SSH só por chave, você ficaria fora." >&2
    exit 1
fi
usermod -aG wheel "$ADMIN"
ssh-keygen -l -f "$CHAVE_DO_CI" >/dev/null

passo "Fuso UTC, o das tarefas agendadas e da janela de manutenção"
timedatectl set-timezone UTC

passo "Sistema atualizado e pacotes de base"
dnf -y upgrade
# O jq lê a resposta da API do GitHub no deploy da madrugada; o audit registra quem lê os registros de
# acesso.
dnf -y install dnf-automatic dnf-plugins-core firewalld nftables git curl jq openssl util-linux sudo \
    audit

passo "Atualização automática só de segurança, aplicada na janela, com reinício quando pedido"
sed -i \
    -e 's/^upgrade_type *=.*/upgrade_type = security/' \
    -e 's/^apply_updates *=.*/apply_updates = yes/' \
    -e 's/^reboot *=.*/reboot = when-needed/' \
    /etc/dnf/automatic.conf
mkdir -p /etc/systemd/system/dnf-automatic.timer.d

passo "Firewall: só o SSH, nas portas em que o sshd escuta, HTTP e HTTPS"
# A porta do SSH é a que o sshd já usa, lida da configuração efetiva dele: a HostGator entrega a
# máquina com a 22022, e liberar só a 22 deixaria o administrador e o deploy fora depois do preparo.
PORTAS_SSH=$(sshd -T | awk '$1 == "port" {printf "%s ", $2}')
if [ -z "$PORTAS_SSH" ]; then
    echo "Não deu para ler a porta do sshd; o firewall ficaria sem o SSH." >&2
    exit 1
fi
systemctl enable --now firewalld
firewall-cmd --permanent --zone=public --add-service=http --add-service=https
for porta in $PORTAS_SSH; do
    if [ "$porta" = 22 ]; then
        firewall-cmd --permanent --zone=public --add-service=ssh
    else
        firewall-cmd --permanent --zone=public --add-port="$porta/tcp"
    fi
done
case " $PORTAS_SSH" in
    *" 22 "*) ;;
    *) firewall-cmd --permanent --zone=public --remove-service=ssh >/dev/null 2>&1 || true ;;
esac
firewall-cmd --permanent --zone=public --remove-service=cockpit >/dev/null 2>&1 || true
firewall-cmd --reload
echo "SSH liberado no firewall nas portas: $PORTAS_SSH"

passo "SSH só por chave e sem root"
# O sshd fica com o primeiro valor que lê, e os arquivos desta pasta são lidos em ordem alfabética:
# o prefixo 00 vem antes de qualquer arquivo de fábrica que libere senha ou root.
cat > /etc/ssh/sshd_config.d/00-ecrx-caixa.conf <<'FIM'
PermitRootLogin no
PasswordAuthentication no
KbdInteractiveAuthentication no
FIM
sshd -t
systemctl reload sshd

passo "Swap de 1 GB, usado só no aperto"
if [ -z "$(swapon --show=NAME --noheadings)" ]; then
    dd if=/dev/zero of=/swapfile bs=1M count=1024 status=none
    chmod 600 /swapfile
    mkswap /swapfile >/dev/null
    swapon /swapfile
    grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap defaults 0 0' >> /etc/fstab
else
    echo "A máquina já tem swap, mantido:"
    swapon --show
fi
echo 'vm.swappiness = 10' > /etc/sysctl.d/90-ecrx-caixa.conf
sysctl --quiet --system

passo "Logs do sistema e dos contêineres por 7 dias, no journald"
# Os logs podem levar o endereço de quem acessa: um arquivo por dia, apagado depois de 7, com teto
# de espaço.
mkdir -p /etc/systemd/journald.conf.d
cat > /etc/systemd/journald.conf.d/ecrx-caixa.conf <<'FIM'
[Journal]
Storage=persistent
MaxRetentionSec=7day
MaxFileSec=1day
SystemMaxUse=1G
FIM
systemctl restart systemd-journald

passo "Docker, do repositório oficial, com os logs dos contêineres no journald"
# O podman da instalação de fábrica disputa os mesmos pacotes com o Docker.
dnf -y remove podman runc >/dev/null 2>&1 || true
dnf config-manager --add-repo https://download.docker.com/linux/rhel/docker-ce.repo
dnf -y install docker-ce docker-ce-cli containerd.io docker-compose-plugin
mkdir -p /etc/docker
cat > /etc/docker/daemon.json <<'FIM'
{
  "log-driver": "journald"
}
FIM
systemctl enable docker
systemctl restart docker

passo "Repositório público, de onde o deploy lê o compose do commit"
mkdir -p /opt/ecrx-caixa
if [ ! -d "$REPOSITORIO/.git" ]; then
    git clone --quiet "$FONTE" "$REPOSITORIO"
fi
install -d -m 700 "$ESTADO"

passo "Limite de conexões simultâneas por origem às portas do proxy"
# Copiado para fora do repositório, como o script de deploy: um commit não muda o firewall sozinho, e
# rodar o preparo de novo aplica o limite mudado. Na volta da máquina, a unidade o carrega antes do
# Docker.
install -D -m 600 "$REPOSITORIO/operacao/vps/limite-de-conexoes.nft" /etc/nftables/ecrx-caixa-limite.nft
install -m 644 "$REPOSITORIO/operacao/vps/systemd/ecrx-caixa-limite.service" /etc/systemd/system/
systemctl daemon-reload
systemctl enable ecrx-caixa-limite.service
systemctl restart ecrx-caixa-limite.service

passo "Registros de acesso: a pasta, só do usuário da aplicação, e o registro de quem a lê"
# O Marco Civil manda guardar os registros de acesso por seis meses, e o decreto que o regulamenta pede
# acesso restrito, autenticação de quem acessa e um inventário dos acessos. A pasta é do usuário da
# aplicação, que escreve nela, e na máquina só o root a lê, alcançado por SSH com chave e sudo com a
# senha do administrador. A de cima, só do root, guarda também o inventário da consulta. A pasta
# existe mesmo com a guarda desligada: sem ela, o Docker criaria a pasta montada como do root, e a
# aplicação, sem poder escrever, não subiria.
install -d -m 700 -o root -g root /var/log/ecrx-caixa
install -d -m 700 -o "$UID_DA_APLICACAO" -g "$UID_DA_APLICACAO" /var/log/ecrx-caixa/acessos
install -m 600 -o root -g root "$REPOSITORIO/operacao/vps/auditd/ecrx-caixa-acessos.rules" \
    /etc/audit/rules.d/ecrx-caixa-acessos.rules
systemctl enable --now auditd
augenrules --load >/dev/null

passo "Scripts do deploy fora do repositório, e o usuário do CI, cuja chave só roda o de deploy"
id implantacao >/dev/null 2>&1 || useradd --system --create-home --shell /bin/sh implantacao
install -m 700 -o root -g root "$REPOSITORIO/operacao/vps/implantar.sh" "$IMPLANTAR"
# O do timer da madrugada escolhe o commit que vai ao ar: fica fora do repositório pela mesma razão.
install -m 700 -o root -g root "$REPOSITORIO/operacao/vps/implantar-agendado.sh" "$IMPLANTAR_AGENDADO"
casa_implantacao=$(getent passwd implantacao | cut -d: -f6)
install -d -m 700 -o implantacao -g implantacao "$casa_implantacao/.ssh"
printf 'restrict,command="sudo %s" %s\n' "$IMPLANTAR" "$(cat "$CHAVE_DO_CI")" \
    > "$casa_implantacao/.ssh/authorized_keys"
chown implantacao:implantacao "$casa_implantacao/.ssh/authorized_keys"
chmod 600 "$casa_implantacao/.ssh/authorized_keys"
# O sudo apaga o ambiente, e é nele que o SHA pedido chega: só este script o recebe, e sem
# argumento nenhum, que é o que as aspas vazias exigem.
cat > /etc/sudoers.d/ecrx-caixa-implantacao <<FIM
Defaults!$IMPLANTAR env_keep += "SSH_ORIGINAL_COMMAND"
implantacao ALL=(root) NOPASSWD: $IMPLANTAR ""
FIM
chmod 440 /etc/sudoers.d/ecrx-caixa-implantacao
visudo -cf /etc/sudoers.d/ecrx-caixa-implantacao >/dev/null

passo "Configuração, gerada uma vez"
if [ ! -f "$CONFIGURACAO/ecrx-caixa.env" ]; then
    sh "$REPOSITORIO/operacao/vps/criar-configuracao.sh" "$CONFIGURACAO"
fi
# A máquina preparada antes do Inter ganha a pasta e o arquivo dele, vazios; o que já existe fica.
mkdir -p "$CONFIGURACAO/inter"
if [ ! -f "$CONFIGURACAO/inter.env" ]; then
    (umask 077 && : > "$CONFIGURACAO/inter.env")
fi
chown "$UID_DA_APLICACAO:$UID_DA_APLICACAO" "$CONFIGURACAO/efi" "$CONFIGURACAO/inter"
chmod 700 "$CONFIGURACAO/efi" "$CONFIGURACAO/inter"

passo "Tarefas agendadas: a atualização agora; o deploy da madrugada, a cópia, o vigia, os alertas de recusas e de erros e o fechamento dos registros de acesso a partir do boot"
install -m 644 "$REPOSITORIO/operacao/vps/systemd/dnf-automatic.timer.d/janela.conf" \
    /etc/systemd/system/dnf-automatic.timer.d/janela.conf
install -m 644 "$REPOSITORIO"/operacao/vps/systemd/ecrx-caixa-*.service \
    "$REPOSITORIO"/operacao/vps/systemd/ecrx-caixa-*.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now dnf-automatic.timer
# Parados até o primeiro deploy, que é quando a configuração está preenchida e há versão para
# copiar, aplicação para conferir e log para ler.
systemctl enable ecrx-caixa-implantar.timer ecrx-caixa-copia.timer ecrx-caixa-vigia.timer \
    ecrx-caixa-recusas.timer ecrx-caixa-erros.timer ecrx-caixa-acessos.timer

echo "Pronto. Preencha $CONFIGURACAO/ecrx-caixa.env e siga a primeira publicação."
