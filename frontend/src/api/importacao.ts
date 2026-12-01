import { chamarApi } from './cliente'
import type { TipoProduto } from './cadastro'

/**
 * Um item que o modelo leu, como o servidor o conferiu pelas regras do cadastro. As pendências impedem o
 * cadastro até serem corrigidas, como o preço que não foi lido; os avisos só pedem conferência, como o
 * preço zero. Campo que o modelo não leu não vem.
 */
export type ItemLido = {
  nome: string
  preco?: number | null
  unidade?: string | null
  categoria?: string | null
  tipo: TipoProduto
  pendencias: string[]
  avisos: string[]
}

export type RascunhoLido = {
  itens: ItemLido[]
  /** O modelo chegou ao máximo de itens por envio, e a foto ou o texto pode ter mais. */
  limiteAtingido: boolean
}

export type UsoDaLeitura = {
  /** Se este servidor tem o recurso ligado; desligado, a tela nem oferece a leitura. */
  ligado: boolean
  teto: number
  restantesHoje: number
  /** O dia, como AAAA-MM-DD, em que os envios do dia recomeçam. */
  voltaEm: string
}

/**
 * Quanto a tela espera a leitura: o servidor espera o modelo por até dois minutos e responde a falha
 * antes deste prazo, que fica só para a rede que caiu no meio.
 */
export const TEMPO_DA_LEITURA = 130_000

export const importacao = {
  uso: () => chamarApi<UsoDaLeitura>('/api/importacao/uso'),
  lerTexto: (texto: string, sinal?: AbortSignal) => chamarApi<RascunhoLido>('/api/importacao/texto', {
    metodo: 'POST', corpo: { texto }, tempoLimite: TEMPO_DA_LEITURA, sinal,
  }),
  lerFoto: (jpeg: Blob, sinal?: AbortSignal) => {
    const corpo = new FormData()
    corpo.append('foto', jpeg, 'catalogo.jpg')
    return chamarApi<RascunhoLido>('/api/importacao/foto', {
      metodo: 'POST', corpo, tempoLimite: TEMPO_DA_LEITURA, sinal,
    })
  },
}

/**
 * Se o recurso estava ligado na última resposta do servidor, por Conta e usuário, para a tela de
 * produtos mostrar o botão também sem rede, quando ele diz que a leitura volta com a internet. Fica só
 * na memória da aba: nada novo vai ao armazenamento do aparelho.
 */
const ligadoConhecido = new Map<string, boolean>()

export function lembrarLigado(chave: string, ligado: boolean): void {
  ligadoConhecido.set(chave, ligado)
}

export function ligadoDaUltimaResposta(chave: string): boolean {
  return ligadoConhecido.get(chave) ?? false
}
