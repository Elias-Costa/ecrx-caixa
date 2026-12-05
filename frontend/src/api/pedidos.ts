import { chamarApi } from './cliente'
import { TEMPO_DA_LEITURA, type UsoDaLeitura } from './importacao'

/** Um item do catálogo como vai para a leitura: só o nome e a unidade, sem id nem preço. */
export type ItemDoCatalogoEnviado = { nome: string; unidade: string | null }

/**
 * Um item do catálogo que o pedido trouxe. A posição é a do item na lista enviada, de 1 em diante; a
 * quantidade vem na unidade do item, e falta quando o modelo não a converteu ou ela fura a regra da
 * venda, que então vem nas pendências.
 */
export type ItemDoPedidoLido = {
  posicao: number
  quantidade: number | null
  trecho: string
  pendencias: string[]
  /**
   * Por que o trecho não confirma o item: tem palavra que o pedido não tem, nada parecido com o nome, ou
   * o pedido traz outro tamanho que o do item.
   * Não é pendência: o item vem desmarcado e se inclui sem corrigir nada. O campo nasceu depois dos
   * outros, e a falta dele vale como nenhum aviso.
   */
  avisos?: string[]
}

export type RascunhoDoPedido = {
  itens: ItemDoPedidoLido[]
  /** O que o pedido traz e o catálogo enviado não tem, com as palavras do pedido. */
  naoAchados: { trecho: string }[]
  /** O modelo chegou ao máximo de uma das listas, e o pedido pode ter mais. */
  limiteAtingido: boolean
}

export const pedidos = {
  uso: () => chamarApi<UsoDaLeitura>('/api/pedidos/uso'),
  lerTexto: (texto: string, catalogo: ItemDoCatalogoEnviado[], sinal?: AbortSignal) =>
    chamarApi<RascunhoDoPedido>('/api/pedidos/texto', {
      metodo: 'POST', corpo: { texto, catalogo }, tempoLimite: TEMPO_DA_LEITURA, sinal,
    }),
}

/**
 * Se a leitura estava ligada na última resposta do servidor, por Conta e usuário, para o Vender
 * mostrar o botão também sem rede, quando ele diz que a leitura volta com a internet. Fica só na
 * memória da aba: nada novo vai ao armazenamento do aparelho.
 */
const ligadoConhecido = new Map<string, boolean>()

export function lembrarPedidoLigado(chave: string, ligado: boolean): void {
  ligadoConhecido.set(chave, ligado)
}

export function pedidoLigadoDaUltimaResposta(chave: string): boolean {
  return ligadoConhecido.get(chave) ?? false
}
