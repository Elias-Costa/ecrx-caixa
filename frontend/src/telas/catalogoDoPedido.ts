import type { Produto } from '../api/cadastro'
import { paraBusca } from '../textoDeBusca'

/** O máximo de itens do catálogo que vão para uma leitura, o mesmo que o servidor aceita. */
export const MAXIMO_DO_CATALOGO = 300

/** As letras do começo que comparam duas palavras: pegam abreviação e plural. */
const LETRAS_DO_COMECO = 3

/**
 * Com quatro letras ou mais, a palavra que começa pela outra é a mesma, abreviada ou no plural; com
 * três, é só o mesmo começo, que sal e salame também têm.
 */
const LETRAS_DO_PREFIXO = 4

/** Os graus de parecido, do mais forte ao mais fraco: na vez de cada palavra, o mais forte entra antes. */
const MESMA_PALAVRA = 3
const MESMO_COMECO = 2
const MESMA_GRAFIA = 1
const NENHUM = 0

/**
 * As trocas da grafia simplificada, nesta ordem, cada uma sobre o resultado da anterior. Juntam o que
 * soa igual e se escreve diferente no começo da palavra, onde a comparação olha: sebola e cebola, xuxu
 * e chuchu, kiabo e quiabo, giló e jiló, mussarela e muçarela.
 */
const TROCAS_DA_GRAFIA: [RegExp, string][] = [
  [/[cs]h/g, 'x'],
  [/ph/g, 'f'],
  [/lh/g, 'li'],
  [/nh/g, 'ni'],
  [/qu/g, 'k'],
  [/q/g, 'k'],
  [/gu(?=[ei])/g, 'g'],
  [/g(?=[ei])/g, 'j'],
  [/[sx]c(?=[ei])/g, 's'],
  [/c(?=[ei])/g, 's'],
  [/c/g, 'k'],
  [/ss/g, 's'],
  [/z/g, 's'],
  [/y/g, 'i'],
  [/w/g, 'v'],
  [/h/g, ''],
]

export type CatalogoDoPedido = {
  /** Os itens na ordem em que vão, que é a ordem em que a resposta volta a eles. */
  itens: Produto[]
  /** O catálogo tinha mais itens que o máximo, e uma parte ficou de fora. */
  cortado: boolean
}

type Palavra = {
  /** Como a busca compara: sem acento e em minúsculas. */
  busca: string
  grafia: string
}

/**
 * A palavra pela grafia simplificada, para o erro de digitação que troca uma letra pela outra de mesmo
 * som no começo da palavra achar o item. O ç vira s antes de sair o acento, que faria dele um c, e o c
 * viraria k. O servidor repete esta grafia para conferir o trecho de cada item lido, e os casos de
 * catalogoDoPedido.casos.json prendem as duas cópias.
 */
export function grafiaSimplificada(palavra: string): string {
  let grafia = paraBusca(palavra.normalize('NFC').toLocaleLowerCase('pt-BR').replaceAll('ç', 's'))
  for (const [de, para] of TROCAS_DA_GRAFIA) grafia = grafia.replace(de, para)
  return grafia.replace(/(\p{L})\1+/gu, '$1')
}

function palavras(texto: string): Palavra[] {
  return texto.normalize('NFC').split(/[^\p{L}\p{M}\p{N}]+/u)
    .map((palavra) => ({ busca: paraBusca(palavra), grafia: grafiaSimplificada(palavra) }))
    .filter((palavra) => palavra.busca.length >= LETRAS_DO_COMECO)
}

/** A primeira vez de cada palavra, na ordem do pedido: a repetida não ganha outra vez. */
function semRepetir(doPedido: Palavra[]): Palavra[] {
  const vistas = new Set<string>()
  return doPedido.filter((palavra) => {
    if (vistas.has(palavra.busca)) return false
    vistas.add(palavra.busca)
    return true
  })
}

function comecoDe(texto: string): string {
  return texto.slice(0, LETRAS_DO_COMECO)
}

function grau(doPedido: Palavra, doNome: Palavra): number {
  const pedidoMaisCurto = doPedido.busca.length <= doNome.busca.length
  const curta = pedidoMaisCurto ? doPedido.busca : doNome.busca
  const longa = pedidoMaisCurto ? doNome.busca : doPedido.busca
  if (curta === longa || (curta.length >= LETRAS_DO_PREFIXO && longa.startsWith(curta))) return MESMA_PALAVRA
  if (comecoDe(doPedido.busca) === comecoDe(doNome.busca)) return MESMO_COMECO
  const grafiasComComeco = doPedido.grafia.length >= LETRAS_DO_COMECO && doNome.grafia.length >= LETRAS_DO_COMECO
  if (grafiasComComeco && comecoDe(doPedido.grafia) === comecoDe(doNome.grafia)) return MESMA_GRAFIA
  return NENHUM
}

/** O grau do item para cada palavra do pedido: o mais forte entre as palavras do nome. */
function grausDoItem(doNome: Palavra[], doPedido: Palavra[]): number[] {
  return doPedido.map((palavra) => doNome.reduce((maior, doItem) => Math.max(maior, grau(palavra, doItem)), NENHUM))
}

function compararPorCodigo(a: string, b: string): number {
  if (a < b) return -1
  if (a > b) return 1
  return 0
}

/**
 * Pelo nome sem acento e em minúsculas, comparado caractere a caractere, e pelo nome no empate. Não usa
 * o localeCompare porque o eval repete este corte em Java, e o Collator do Java ignora o espaço que o do
 * navegador conta: a mesma lista sairia em outra ordem, e o eval mediria outro corte.
 */
function emOrdemAlfabetica(produtos: Produto[]): Produto[] {
  return produtos.map((produto) => ({ produto, chave: paraBusca(produto.nome) }))
    .sort((a, b) => compararPorCodigo(a.chave, b.chave) || compararPorCodigo(a.produto.nome, b.produto.nome))
    .map(({ produto }) => produto)
}

/**
 * Os itens do catálogo que vão com o pedido. Até o máximo, vão todos, em ordem alfabética. Acima dele,
 * cada palavra do pedido tem a sua vez, em rodadas: na rodada n, cada uma oferece o n-ésimo item mais
 * parecido com ela, que entra se ainda não entrou; se já entrou, a palavra espera a rodada seguinte.
 * Assim o item do fim do alfabeto não perde para o começo, e a palavra comum a centenas de itens, como
 * litros, toma no máximo uma vaga por rodada. Na lista de cada palavra, vem antes a palavra igual, ou a
 * que começa pela outra; depois o mesmo começo; depois o mesmo começo pela grafia simplificada. No mesmo
 * grau, vem antes o item parecido com mais palavras do pedido, que tende a ser o que o pedido descreve, e
 * depois a ordem alfabética. Acabadas as listas, o resto completa em ordem alfabética. É prioridade, não
 * casamento: quem casa o item é a leitura, e o custo de cada leitura não cresce com o catálogo.
 */
export function catalogoDoPedido(produtos: Produto[], pedido: string, maximo = MAXIMO_DO_CATALOGO): CatalogoDoPedido {
  const ordenados = emOrdemAlfabetica(produtos)
  if (ordenados.length <= maximo) return { itens: ordenados, cortado: false }

  const doPedido = semRepetir(palavras(pedido))
  const graus = ordenados.map((produto) => grausDoItem(palavras(produto.nome), doPedido))
  const parecidas = graus.map((doItem) => doItem.filter((grauDaPalavra) => grauDaPalavra > NENHUM).length)
  const listas = doPedido.map((_, coluna) => graus.map((_, indice) => indice)
    .filter((indice) => graus[indice][coluna] > NENHUM)
    .sort((a, b) => graus[b][coluna] - graus[a][coluna] || parecidas[b] - parecidas[a] || a - b))

  const escolhidos: number[] = []
  const entrou = new Set<number>()
  const rodadas = listas.reduce((maior, lista) => Math.max(maior, lista.length), 0)
  for (let rodada = 0; rodada < rodadas && escolhidos.length < maximo; rodada++) {
    for (const lista of listas) {
      if (rodada >= lista.length || escolhidos.length >= maximo) continue
      const indice = lista[rodada]
      if (entrou.has(indice)) continue
      entrou.add(indice)
      escolhidos.push(indice)
    }
  }
  for (let indice = 0; indice < ordenados.length && escolhidos.length < maximo; indice++) {
    if (entrou.has(indice)) continue
    entrou.add(indice)
    escolhidos.push(indice)
  }
  return { itens: escolhidos.map((indice) => ordenados[indice]), cortado: true }
}
