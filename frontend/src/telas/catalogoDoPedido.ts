import type { Produto } from '../api/cadastro'
import { paraBusca } from '../textoDeBusca'

/** O máximo de itens do catálogo que vão para uma leitura, o mesmo que o servidor aceita. */
export const MAXIMO_DO_CATALOGO = 300

/** As letras que comparam duas palavras: o começo, para pegar abreviação e plural. */
const LETRAS_DA_COMPARACAO = 3

export type CatalogoDoPedido = {
  /** Os itens na ordem em que vão, que é a ordem em que a resposta volta a eles. */
  itens: Produto[]
  /** O catálogo tinha mais itens que o máximo, e uma parte ficou de fora. */
  cortado: boolean
}

function palavras(texto: string): string[] {
  return paraBusca(texto).split(/[^\p{L}\p{N}]+/u).filter((palavra) => palavra.length >= LETRAS_DA_COMPARACAO)
}

function emOrdemAlfabetica(produtos: Produto[]): Produto[] {
  return [...produtos].sort((a, b) => a.nome.localeCompare(b.nome, 'pt-BR'))
}

/**
 * Os itens do catálogo que vão com o pedido. Até o máximo, vão todos, em ordem alfabética. Acima dele,
 * vão primeiro os que têm uma palavra com as mesmas três primeiras letras de uma palavra do pedido, sem
 * acento nem maiúscula, e depois os outros, cada grupo em ordem alfabética, até o máximo: o custo de
 * cada leitura não cresce com o catálogo. É prioridade, não casamento; quem casa o item é a leitura.
 */
export function catalogoDoPedido(produtos: Produto[], pedido: string): CatalogoDoPedido {
  const ordenados = emOrdemAlfabetica(produtos)
  if (ordenados.length <= MAXIMO_DO_CATALOGO) return { itens: ordenados, cortado: false }
  const comecos = new Set(palavras(pedido).map((palavra) => palavra.slice(0, LETRAS_DA_COMPARACAO)))
  const parecidos: Produto[] = []
  const outros: Produto[] = []
  for (const produto of ordenados) {
    const parecido = palavras(produto.nome).some((palavra) => comecos.has(palavra.slice(0, LETRAS_DA_COMPARACAO)))
    if (parecido) parecidos.push(produto)
    else outros.push(produto)
  }
  return { itens: [...parecidos, ...outros].slice(0, MAXIMO_DO_CATALOGO), cortado: true }
}
