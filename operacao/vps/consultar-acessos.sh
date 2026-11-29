#!/bin/sh
# Consulta do registro de acesso, para atender uma ordem judicial: o único caminho de leitura dos
# registros que a operação documenta. O Marco Civil só deixa entregá-los por ordem judicial, e o
# decreto que o regulamenta pede um inventário de cada acesso a eles, com o momento, a duração, quem
# acessou e o arquivo acessado. Este script grava esse inventário antes e depois da leitura.
#
# A leitura roda na imagem da cópia, que tem o age, com a chave privada montada só para o comando: os
# dias fechados estão cifrados, e a chave não fica na máquina. O resultado sai cifrado para a chave
# pública das cópias, no arquivo de saída, para ser copiado ao computador do mantenedor e decifrado
# lá; nem ele fica em claro aqui.
#
# O motivo, lido do terminal, é o número do processo ou da ordem, nunca o nome de alguém. O inventário
# fica 5 anos, como as outras provas do mantenedor; não guarda o filtro, que diria de quem se tratava.
#
# Uso, como root, na pasta operacao/vps:
#   sh consultar-acessos.sh <primeiro dia> <último dia> <arquivo da chave privada> <arquivo de saída> \
#     [conta=<id> | usuario=<id> | origem=<IP>]
# Os dias em AAAA-MM-DD, em UTC. Depois, apague a chave privada da máquina.
set -eu

PRIMEIRO=${1:?informe o primeiro dia, AAAA-MM-DD}
ULTIMO=${2:?informe o último dia, AAAA-MM-DD}
CHAVE=${3:?informe o arquivo da chave privada das cópias}
SAIDA=${4:?informe o arquivo de saída, que sai cifrado}
FILTRO=${5:-}
AQUI=$(cd "$(dirname "$0")" && pwd)
INVENTARIO=${ECRX_CAIXA_ACESSOS_INVENTARIO:-/var/log/ecrx-caixa/inventario-dos-acessos.log}

# Sem conferir se é root: na VPS, só o root escreve no inventário, e a linha do início é gravada antes
# da leitura, então quem não pode registrar também não chega a ler.
if [ ! -r "$CHAVE" ]; then
    echo "Não consegui ler a chave privada em $CHAVE." >&2
    exit 1
fi

printf 'Motivo (número do processo ou da ordem): ' >&2
read -r motivo
# Uma linha do inventário por campo=valor: o que não for letra sem acento, algarismo ou ._/:- vira _.
motivo=$(printf '%s' "$motivo" | tr -c 'A-Za-z0-9._/:-' '_')
if [ -z "$motivo" ]; then
    echo "Sem motivo, a consulta não acontece." >&2
    exit 1
fi
quem=${SUDO_USER:-$(logname 2>/dev/null || id -un)}

umask 077
inicio=$(date -u +%s)
printf 'consulta.inicio instante=%s quem=%s motivo=%s de=%s ate=%s\n' \
    "$(date -u -d "@$inicio" +%Y-%m-%dT%H:%M:%SZ)" "$quem" "$motivo" "$PRIMEIRO" "$ULTIMO" \
    >> "$INVENTARIO"

resumo=$(mktemp)
resultado=entregue
# O filtro vai sem aspas de propósito: vazio, não vira argumento nenhum.
if ! sh "$AQUI/compose.sh" --profile acessos run --rm -T --no-deps --user 0:0 \
        -v "$CHAVE:/chave/chave-privada.txt:ro" \
        acessos sh /registro-de-acesso/ler-dias.sh "$PRIMEIRO" "$ULTIMO" $FILTRO \
        > "$SAIDA" 2> "$resumo"; then
    resultado=falhou
fi
fim=$(date -u +%s)

arquivos=$(sed -n 's/^arquivo=//p' "$resumo" | paste -sd, -)
linhas=$(sed -n 's/^linhas=//p' "$resumo")
printf 'consulta.fim instante=%s quem=%s motivo=%s duracao_s=%s arquivos=%s linhas=%s resultado=%s\n' \
    "$(date -u -d "@$fim" +%Y-%m-%dT%H:%M:%SZ)" "$quem" "$motivo" "$((fim - inicio))" \
    "${arquivos:--}" "${linhas:-0}" "$resultado" >> "$INVENTARIO"

# O que não é do inventário, como um erro do age, vai para quem rodou.
grep -v -e '^arquivo=' -e '^linhas=' "$resumo" >&2 || true
rm -f "$resumo"

if [ "$resultado" = falhou ]; then
    echo "A consulta falhou; o inventário registrou a tentativa." >&2
    exit 1
fi
echo "Pronto: ${linhas:-0} linhas em $SAIDA, cifrado para a chave pública das cópias." >&2
