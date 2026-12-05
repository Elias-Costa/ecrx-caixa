/*
 * A mensagem de cobrança do fiado, montada no aparelho e mandada pela própria Conta, pelo aplicativo
 * que ela escolher. O sistema não fala com o cliente da Conta. O texto é particular, para quem deve, e
 * diz só o valor, as datas e como pagar, sem nada que exponha o cliente a constrangimento (art. 42 do
 * Código de Defesa do Consumidor).
 */
import type { Divida } from '../api/fiado'
import { dataSemHora, moeda } from '../formatos'
import { montarBrCode } from './brCode'

/**
 * Quantas vendas vão uma por linha. Quem compra todo dia e paga no fim do mês chega a trinta, e trinta
 * linhas antes do Pix escondem o código no fim de uma mensagem longa; as outras viram uma linha só.
 */
export const VENDAS_POR_LINHA = 10

type Cobranca = {
  nomeCliente: string
  nomeNegocio: string
  /** As vendas com saldo do cliente, em qualquer ordem. */
  dividas: readonly Divida[]
  chavePix?: string
  cidadePix?: string
}

function centavos(valor: number): number {
  return Math.round(valor * 100)
}

function dinheiro(emCentavos: number): string {
  return moeda.format(emCentavos / 100)
}

function dia(divida: Divida): string {
  return dataSemHora.format(new Date(divida.concluidoEm))
}

/** As vendas que não couberam, numa linha com quantas são, de quando e quanto somam. */
function linhaDasOutras(outras: readonly Divida[]): string {
  const quantas = outras.length === 1 ? 'Mais 1 venda' : `Mais ${outras.length} vendas`
  const primeiro = dia(outras[0])
  const ultimo = dia(outras[outras.length - 1])
  const quando = primeiro === ultimo ? `em ${primeiro}` : `de ${primeiro} a ${ultimo}`
  const soma = outras.reduce((total, divida) => total + centavos(divida.saldoDevedor), 0)
  return `${quantas}, ${quando}: ${dinheiro(soma)}`
}

/**
 * O texto da cobrança de um cliente: o nome do negócio sozinho na primeira linha, porque o aparelho não
 * sabe se ele pede "na" ou "no"; o total; a data e o saldo de cada venda, da mais antiga para a mais
 * nova, que é a que se cobra antes; e, quando a Conta tem chave Pix, o copia e cola do total, sem
 * identificador da cobrança, como o QR do balcão.
 */
export function mensagemDeCobranca({ nomeCliente, nomeNegocio, dividas, chavePix, cidadePix }: Cobranca): string {
  const emOrdem = [...dividas].sort((a, b) => Date.parse(a.concluidoEm) - Date.parse(b.concluidoEm))
  // Em centavos, para a soma de valores de duas casas não juntar o erro do ponto flutuante.
  const total = emOrdem.reduce((soma, divida) => soma + centavos(divida.saldoDevedor), 0)

  const linhas = [nomeNegocio, `Olá, ${nomeCliente}. Seu saldo em aberto é de ${dinheiro(total)}:`]
  for (const divida of emOrdem.slice(0, VENDAS_POR_LINHA)) {
    linhas.push(`${dia(divida)}: ${dinheiro(centavos(divida.saldoDevedor))}`)
  }
  if (emOrdem.length > VENDAS_POR_LINHA) linhas.push(linhaDasOutras(emOrdem.slice(VENDAS_POR_LINHA)))

  const codigo = chavePix && cidadePix ? montarBrCode(chavePix, nomeNegocio, cidadePix, total / 100) : null
  if (codigo) {
    linhas.push('Para pagar por Pix, copie o código abaixo e cole no aplicativo do seu banco:', codigo)
  }
  return linhas.join('\n')
}
