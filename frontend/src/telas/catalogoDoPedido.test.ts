import { describe, expect, it } from 'vitest'
import type { Produto } from '../api/cadastro'
import { catalogoDoPedido, grafiaSimplificada, MAXIMO_DO_CATALOGO } from './catalogoDoPedido'
import casos from './catalogoDoPedido.casos.json'

function produto(nome: string): Produto {
  return { id: nome, tipo: 'PRODUTO', nome, preco: 1, codigo: null, categoria: null, unidade: 'un', atributos: {} }
}

function catalogo(quantos: number): Produto[] {
  return Array.from({ length: quantos }, (_, indice) => produto(`Item ${String(indice + 1).padStart(3, '0')}`))
}

// Os casos moram num arquivo que os testes do servidor também leem: o eval repete o corte em Java, o
// servidor repete a grafia para conferir o trecho de cada item lido, e os dois lados têm de dar o mesmo
// resultado.
describe('a grafia simplificada', () => {
  it.each(casos.grafias)('$troca: $palavra vira $grafia', ({ palavra, grafia }) => {
    expect(grafiaSimplificada(palavra)).toBe(grafia)
  })
})

describe('o catálogo que vai com o pedido', () => {
  it.each(casos.cortes)('$caso', ({ maximo, pedido, catalogo: nomes, enviados, cortado }) => {
    const resultado = catalogoDoPedido(nomes.map(produto), pedido, maximo)

    expect(resultado.itens.map((item) => item.nome)).toEqual(enviados)
    expect(resultado.cortado).toBe(cortado)
  })

  it('até o máximo do servidor, vão todos, em ordem alfabética, sem corte', () => {
    const { itens, cortado } = catalogoDoPedido([produto('Pão francês'), produto('Água mineral'), produto('Café')], 'um café')

    expect(itens.map((item) => item.nome)).toEqual(['Água mineral', 'Café', 'Pão francês'])
    expect(cortado).toBe(false)
  })

  it('acima do máximo do servidor, vão 300, os parecidos com o pedido primeiro, na vez de cada palavra', () => {
    const produtos = [...catalogo(400), produto('Queijo minas'), produto('Pão de queijo'), produto('Presunto cozido'),
      produto('Água sem gás')]

    const { itens, cortado } = catalogoDoPedido(produtos, 'Quero meio quilo de QUEIJOS e uma agua, e pao')

    expect(cortado).toBe(true)
    expect(itens).toHaveLength(MAXIMO_DO_CATALOGO)
    expect(itens.slice(0, 3).map((item) => item.nome)).toEqual(['Pão de queijo', 'Água sem gás', 'Queijo minas'])
    expect(itens[3].nome).toBe('Item 001')
    expect(itens.map((item) => item.nome)).not.toContain('Presunto cozido')
  })
})
