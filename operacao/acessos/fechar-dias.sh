#!/bin/sh
# Fecha os dias do registro de acesso, uma vez por dia, pelo timer ecrx-caixa-acessos: cada dia UTC
# anterior ao de hoje sai comprimido e cifrado para a chave pública das cópias, e o arquivo em claro é
# apagado; o dia que passou de 184 dias é apagado. Só o dia de hoje, que a aplicação ainda escreve,
# fica em claro.
#
# O Marco Civil manda guardar os registros de acesso por seis meses e o decreto que o regulamenta pede
# que sejam excluídos quando o prazo acabar. 184 dias é o maior período de seis meses do calendário,
# de julho a dezembro: o último acesso de um dia nunca sai antes dos seis meses, nem fica mais de três
# dias além deles. O que estiver em preservados/, por um pedido de guarda cautelar por prazo maior,
# fica fora daqui.
#
# A chave privada não fica na máquina: aqui só se cifra. O cifrado é gravado com outro nome e só toma
# o lugar do claro depois de completo, para uma queda no meio não deixar o dia sem nenhuma das duas
# formas. A comparação dos dias é feita como número, AAAAMMDD, para não depender do date de cada
# sistema além do -d @segundos.
#
# Variáveis:
#   ECRX_CAIXA_COPIA_CHAVE_PUBLICA  chave pública do age, a linha que começa com age1
#   ECRX_CAIXA_ACESSOS_PASTA        a pasta dos registros, /acessos por padrão

set -eu
set -o pipefail

: "${ECRX_CAIXA_COPIA_CHAVE_PUBLICA:?informe a chave pública do age}"
PASTA=${ECRX_CAIXA_ACESSOS_PASTA:-/acessos}
GUARDA_EM_DIAS=184
umask 077

if [ ! -d "$PASTA" ]; then
    echo "Falta a pasta dos registros de acesso, $PASTA." >&2
    exit 1
fi

hoje=$(date -u +%Y%m%d)
limite=$(date -u -d "@$(( $(date -u +%s) - GUARDA_EM_DIAS * 86400 ))" +%Y%m%d)

# O dia do nome do arquivo, como número: acessos-2026-11-28.log.gz.age vira 20261128.
dia_do_arquivo() {
    nome=${1##*/}
    nome=${nome#acessos-}
    echo "${nome%%.*}" | tr -d -
}

# Sobra de uma execução interrompida no meio da cifra; o claro daquele dia continua no lugar.
rm -f "$PASTA"/acessos-*.parcial

falhou=0
for claro in "$PASTA"/acessos-????-??-??.log; do
    [ -e "$claro" ] || continue
    if [ "$(dia_do_arquivo "$claro")" -ge "$hoje" ]; then
        continue
    fi
    cifrado="$claro.gz.age"
    if [ -e "$cifrado" ]; then
        # Os dois só existem juntos se a execução anterior parou entre trocar e apagar, ou se a
        # aplicação escreveu num dia já fechado. Nenhum é apagado sem alguém olhar.
        echo "O dia ${claro##*/} está em claro e cifrado; confira os dois e apague um." >&2
        falhou=1
        continue
    fi
    gzip -c "$claro" | age -r "$ECRX_CAIXA_COPIA_CHAVE_PUBLICA" > "$cifrado.parcial"
    mv "$cifrado.parcial" "$cifrado"
    rm "$claro"
    echo "acessos.fechado arquivo=${cifrado##*/}"
done

for arquivo in "$PASTA"/acessos-????-??-??.log.gz.age "$PASTA"/acessos-????-??-??.log; do
    [ -e "$arquivo" ] || continue
    if [ "$(dia_do_arquivo "$arquivo")" -lt "$limite" ]; then
        rm "$arquivo"
        echo "acessos.expirado arquivo=${arquivo##*/}"
    fi
done

exit "$falhou"
