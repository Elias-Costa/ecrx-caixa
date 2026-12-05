import { describe, expect, it } from 'vitest'
import type { Divida } from '../api/fiado'
import { crc16, montarBrCode } from './brCode'
import { mensagemDeCobranca } from './cobrancaDoFiado'

// O dinheiro sai com o espaço que não quebra entre o R$ e o número, para o valor não se partir no fim
// de uma linha da conversa; a comparação do texto inteiro troca esse espaço pelo comum.
const ESPACO_FIXO = String.fromCharCode(160)
function legivel(texto: string): string {
  return texto.split(ESPACO_FIXO).join(' ')
}

function divida(concluidoEm: string, saldoDevedor: number, vendaId = concluidoEm): Divida {
  return { vendaId, clienteId: 'cliente-1', nomeCliente: 'Maria', concluidoEm, saldoDevedor }
}

/** Uma venda por dia a partir de 01/11/2026, às 9h do balcão, cada uma com o mesmo saldo. */
function vendasDiarias(quantas: number, saldo: number): Divida[] {
  return Array.from({ length: quantas }, (_, i) =>
    divida(`2026-11-${String(i + 1).padStart(2, '0')}T12:00:00Z`, saldo))
}

const CHAVE = 'loja@exemplo.com'

describe('mensagem de cobrança do fiado', () => {
  it('uma venda com chave: o nome do negócio, o total, a data e o Pix do total', () => {
    const texto = mensagemDeCobranca({ nomeCliente: 'Maria', nomeNegocio: 'Cafeteria Aurora',
      dividas: [divida('2026-11-12T15:00:00Z', 47.5)], chavePix: CHAVE, cidadePix: 'Salvador' })

    const codigo = '000201' + '26380014br.gov.bcb.pix0116' + CHAVE + '52040000' + '5303986'
      + '540547.50' + '5802BR' + '5916CAFETERIA AURORA' + '6008SALVADOR' + '62070503***' + '6304'
    expect(legivel(texto)).toBe([
      'Cafeteria Aurora',
      'Olá, Maria. Seu saldo em aberto é de R$ 47,50:',
      '12/11/2026: R$ 47,50',
      'Para pagar por Pix, copie o código abaixo e cole no aplicativo do seu banco:',
      codigo + crc16(codigo),
    ].join('\n'))
    // O código é o mesmo QR estático do balcão, e o CRC dele confere.
    const ultima = texto.split('\n').at(-1)!
    expect(ultima).toBe(montarBrCode(CHAVE, 'Cafeteria Aurora', 'Salvador', 47.5))
    expect(crc16(ultima.slice(0, -4))).toBe(ultima.slice(-4))
  })

  it('várias vendas saem da mais antiga para a mais nova, pelo dia do balcão, com a soma em centavos', () => {
    const texto = mensagemDeCobranca({ nomeCliente: 'Dona Marta', nomeNegocio: 'Mercadinho São José',
      dividas: [
        divida('2026-11-25T14:00:00Z', 0.2),
        // 23h30 do dia 12 no balcão, já dia 13 em UTC.
        divida('2026-11-13T02:30:00Z', 20.1),
        divida('2026-11-12T12:00:00Z', 1234.56),
      ], chavePix: CHAVE, cidadePix: 'Salvador' })

    const linhas = legivel(texto).split('\n')
    // O nome do negócio vem sozinho: uma preposição antes dele erraria o gênero de algum.
    expect(linhas.slice(0, 5)).toEqual([
      'Mercadinho São José',
      'Olá, Dona Marta. Seu saldo em aberto é de R$ 1.254,86:',
      '12/11/2026: R$ 1.234,56',
      '12/11/2026: R$ 20,10',
      '25/11/2026: R$ 0,20',
    ])
    // 20,10 + 0,20 + 1.234,56 em ponto flutuante daria 1254.8599999999999.
    expect(linhas[6]).toContain('54071254.86')
  })

  it('sem chave, sem cidade ou sem código montado, a mensagem sai sem as duas linhas do Pix', () => {
    const sem = (chavePix?: string, cidadePix?: string, nomeNegocio = 'Loja da Esquina') =>
      legivel(mensagemDeCobranca({ nomeCliente: 'Lia', nomeNegocio, chavePix, cidadePix,
        dividas: [divida('2026-11-12T15:00:00Z', 18)] }))
    const esperado = ['Loja da Esquina', 'Olá, Lia. Seu saldo em aberto é de R$ 18,00:', '12/11/2026: R$ 18,00']

    expect(sem()).toBe(esperado.join('\n'))
    expect(sem(CHAVE)).toBe(esperado.join('\n'))
    expect(sem(undefined, 'Salvador')).toBe(esperado.join('\n'))
    // Um nome sem nenhuma letra que o QR aceite não monta o código, e a mensagem não promete o Pix.
    expect(sem(CHAVE, 'Salvador', '☕')).not.toContain('Pix')
  })

  it('até dez vendas vão todas, uma por linha, sem a linha das outras', () => {
    const linhas = legivel(mensagemDeCobranca({ nomeCliente: 'Lia', nomeNegocio: 'Loja',
      dividas: vendasDiarias(10, 5) })).split('\n')

    expect(linhas).toHaveLength(12)
    expect(linhas[1]).toBe('Olá, Lia. Seu saldo em aberto é de R$ 50,00:')
    expect(linhas.at(-1)).toBe('10/11/2026: R$ 5,00')
    expect(linhas.some((linha) => linha.startsWith('Mais'))).toBe(false)
  })

  it('com 25 vendas, as dez mais antigas e uma linha com as outras, o período e a soma', () => {
    const linhas = legivel(mensagemDeCobranca({ nomeCliente: 'Lia', nomeNegocio: 'Loja',
      dividas: vendasDiarias(25, 10).reverse(), chavePix: CHAVE, cidadePix: 'Salvador' })).split('\n')

    // O total e o Pix continuam sendo de todas as vendas, e não só das que aparecem.
    expect(linhas[1]).toBe('Olá, Lia. Seu saldo em aberto é de R$ 250,00:')
    expect(linhas[2]).toBe('01/11/2026: R$ 10,00')
    expect(linhas[11]).toBe('10/11/2026: R$ 10,00')
    expect(linhas[12]).toBe('Mais 15 vendas, de 11/11/2026 a 25/11/2026: R$ 150,00')
    expect(linhas[13]).toBe('Para pagar por Pix, copie o código abaixo e cole no aplicativo do seu banco:')
    expect(linhas[14]).toContain('5406250.00')
    expect(linhas).toHaveLength(15)
  })

  it('a linha das outras fala de uma venda no singular, e das do mesmo dia pela data só', () => {
    const uma = legivel(mensagemDeCobranca({ nomeCliente: 'Lia', nomeNegocio: 'Loja',
      dividas: vendasDiarias(11, 2) })).split('\n')
    expect(uma.at(-1)).toBe('Mais 1 venda, em 11/11/2026: R$ 2,00')

    const mesmoDia = legivel(mensagemDeCobranca({ nomeCliente: 'Lia', nomeNegocio: 'Loja',
      dividas: [...vendasDiarias(10, 2), divida('2026-11-30T12:00:00Z', 3, 'a'),
        divida('2026-11-30T20:00:00Z', 4.5, 'b')] })).split('\n')
    expect(mesmoDia.at(-1)).toBe('Mais 2 vendas, em 30/11/2026: R$ 7,50')
  })
})
