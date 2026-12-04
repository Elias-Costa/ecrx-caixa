import { describe, expect, it } from 'vitest'
import type { Produto } from '../api/cadastro'
import { catalogoDoPedido, MAXIMO_DO_CATALOGO } from './catalogoDoPedido'

function produto(nome: string): Produto {
  return { id: nome, tipo: 'PRODUTO', nome, preco: 1, codigo: null, categoria: null, unidade: 'un', atributos: {} }
}

function catalogo(quantos: number): Produto[] {
  return Array.from({ length: quantos }, (_, indice) => produto(`Item ${String(indice + 1).padStart(3, '0')}`))
}

describe('o catálogo que vai com o pedido', () => {
  it('até o máximo, vão todos, em ordem alfabética, sem corte', () => {
    const { itens, cortado } = catalogoDoPedido([produto('Pão francês'), produto('Água mineral'), produto('Café')], 'um café')

    expect(itens.map((item) => item.nome)).toEqual(['Água mineral', 'Café', 'Pão francês'])
    expect(cortado).toBe(false)
  })

  it('acima do máximo, os parecidos com o pedido vêm primeiro, sem acento nem maiúscula, e o resto completa até o máximo', () => {
    const produtos = [...catalogo(400), produto('Queijo minas'), produto('Pão de queijo'), produto('Presunto cozido'),
      produto('Água sem gás')]

    const { itens, cortado } = catalogoDoPedido(produtos, 'Quero meio quilo de QUEIJOS e uma agua, e pao')

    expect(cortado).toBe(true)
    expect(itens).toHaveLength(MAXIMO_DO_CATALOGO)
    expect(itens.slice(0, 3).map((item) => item.nome)).toEqual(['Água sem gás', 'Pão de queijo', 'Queijo minas'])
    expect(itens[3].nome).toBe('Item 001')
    expect(itens.map((item) => item.nome)).not.toContain('Presunto cozido')
  })

  it('palavra de menos de três letras não puxa item nenhum para a frente', () => {
    const produtos = [...catalogo(300), produto('Ovo caipira')]

    const { itens } = catalogoDoPedido(produtos, '2 ov')

    expect(itens[0].nome).toBe('Item 001')
    expect(itens.map((item) => item.nome)).not.toContain('Ovo caipira')
  })
})
