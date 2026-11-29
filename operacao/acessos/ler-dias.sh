#!/bin/sh
# Lê os dias pedidos do registro de acesso e entrega um CSV com uma linha por acesso (instante, conta,
# usuário, IP e porta de origem), já cifrado para a chave pública das cópias, que é o que sai no
# stdout: nem o resultado fica em claro na máquina. Os nomes dos arquivos lidos e o número de linhas
# entregues saem no stderr, para o inventário.
#
# É a leitura de operacao/vps/consultar-acessos.sh, que grava o inventário dos acessos aos registros e
# a chama com a chave privada montada só para o comando. Não rode à mão: a leitura sem o inventário é
# justamente a que o decreto do Marco Civil não admite.
#
# Uso: sh ler-dias.sh <primeiro dia> <último dia> [conta=<id> | usuario=<id> | origem=<IP>]
# Os dias em AAAA-MM-DD, em UTC, como o nome dos arquivos. Os de preservados/ entram também.
#
# Variáveis:
#   ECRX_CAIXA_COPIA_CHAVE_PUBLICA  chave pública do age, para cifrar o resultado
#   ECRX_CAIXA_ACESSOS_PASTA        a pasta dos registros, /acessos por padrão
#   ECRX_CAIXA_ACESSOS_CHAVE        a chave privada montada, /chave/chave-privada.txt por padrão

set -eu
set -o pipefail

: "${ECRX_CAIXA_COPIA_CHAVE_PUBLICA:?informe a chave pública do age}"
PASTA=${ECRX_CAIXA_ACESSOS_PASTA:-/acessos}
CHAVE=${ECRX_CAIXA_ACESSOS_CHAVE:-/chave/chave-privada.txt}

dia_valido() {
    case "$1" in
        [0-9][0-9][0-9][0-9]-[0-1][0-9]-[0-3][0-9]) return 0 ;;
        *) return 1 ;;
    esac
}

PRIMEIRO=${1:?informe o primeiro dia, AAAA-MM-DD}
ULTIMO=${2:?informe o último dia, AAAA-MM-DD}
FILTRO=${3:-}
if ! dia_valido "$PRIMEIRO" || ! dia_valido "$ULTIMO"; then
    echo "Os dias vão no formato AAAA-MM-DD." >&2
    exit 1
fi
campo=
valor=
if [ -n "$FILTRO" ]; then
    campo=${FILTRO%%=*}
    valor=${FILTRO#*=}
    case "$campo" in
        conta | usuario | origem) ;;
        *)
            echo "O filtro é conta=<id>, usuario=<id> ou origem=<IP>." >&2
            exit 1
            ;;
    esac
fi
if [ ! -r "$CHAVE" ]; then
    echo "Falta a chave privada em $CHAVE." >&2
    exit 1
fi

de=$(echo "$PRIMEIRO" | tr -d -)
ate=$(echo "$ULTIMO" | tr -d -)

# Os arquivos do período, em ordem de dia, os preservados junto; o nome começa pela data.
arquivos=$(find "$PASTA" -maxdepth 2 -type f \( -name 'acessos-*.log' -o -name 'acessos-*.log.gz.age' \) \
    | awk -F/ '{ print $NF " " $0 }' | sort | cut -d' ' -f2-)

ler() {
    for arquivo in $arquivos; do
        nome=${arquivo##*/}
        dia=${nome#acessos-}
        dia=$(echo "${dia%%.*}" | tr -d -)
        if [ "$dia" -lt "$de" ] || [ "$dia" -gt "$ate" ]; then
            continue
        fi
        echo "arquivo=${arquivo#"$PASTA"/}" >&2
        case "$arquivo" in
            *.age) age -d -i "$CHAVE" "$arquivo" | gunzip -c ;;
            *) cat "$arquivo" ;;
        esac
    done
}

{
    echo "instante,conta,usuario,ip,porta"
    ler | awk -v campo="$campo" -v valor="$valor" '
        {
            split("", c)
            for (i = 1; i <= NF; i++) {
                p = index($i, "=")
                c[substr($i, 1, p - 1)] = substr($i, p + 1)
            }
        }
        campo == "" || c[campo] == valor {
            print c["instante"] "," c["conta"] "," c["usuario"] "," c["origem"] "," c["porta"]
            n++
        }
        END { print "linhas=" n + 0 > "/dev/stderr" }'
} | age -r "$ECRX_CAIXA_COPIA_CHAVE_PUBLICA"
