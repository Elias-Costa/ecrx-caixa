import { describe, expect, it } from 'vitest'
import { LADO_MAXIMO, reduzirComo, TAMANHO_ALVO, type Codificador } from './reduzirFoto'

/** Um codificador de mentira: o tamanho do JPEG sai da área e da qualidade, e cada pedido fica anotado. */
function codificadorQueAnota(bytesPorPixel: number) {
  const pedidos: Array<{ largura: number; altura: number; qualidade: number }> = []
  const codificar: Codificador = async (largura, altura, qualidade) => {
    pedidos.push({ largura, altura, qualidade })
    return new Blob([new Uint8Array(Math.round(largura * altura * bytesPorPixel * qualidade))])
  }
  return { pedidos, codificar }
}

describe('redução da foto do catálogo', () => {
  it('a foto do celular desce a 1540 px no lado maior, mantendo a proporção, e sai na primeira qualidade que cabe', async () => {
    const { pedidos, codificar } = codificadorQueAnota(0.2)

    const jpeg = await reduzirComo(4000, 3000, codificar)

    expect(pedidos[0]).toEqual({ largura: LADO_MAXIMO, altura: 1155, qualidade: 0.85 })
    expect(pedidos).toHaveLength(1)
    expect(jpeg.size).toBeLessThanOrEqual(TAMANHO_ALVO)
  })

  it('a foto pequena não cresce', async () => {
    const { pedidos, codificar } = codificadorQueAnota(0.2)

    await reduzirComo(800, 600, codificar)

    expect(pedidos[0]).toMatchObject({ largura: 800, altura: 600 })
  })

  it('a qualidade desce de 0,85 a 0,5 antes de o lado encolher 20%', async () => {
    const { pedidos, codificar } = codificadorQueAnota(0.5)

    const jpeg = await reduzirComo(1540, 1540, codificar)

    expect(pedidos.slice(0, 8).map((pedido) => pedido.qualidade)).toEqual([0.85, 0.8, 0.75, 0.7, 0.65, 0.6, 0.55, 0.5])
    expect(pedidos[8]).toEqual({ largura: 1232, altura: 1232, qualidade: 0.85 })
    expect(jpeg.size).toBeLessThanOrEqual(TAMANHO_ALVO)
  })

  it('o que não cabe nem pequeno demais desiste com uma frase para a tela', async () => {
    const codificar: Codificador = async () => new Blob([new Uint8Array(TAMANHO_ALVO + 1)])

    await expect(reduzirComo(1540, 1540, codificar)).rejects.toThrow(
      'Não foi possível reduzir a foto. Tente outra foto, ou cole o texto.')
  })
})
