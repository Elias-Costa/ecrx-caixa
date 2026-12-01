import { lerTokenDaSessao, renovarTokenDaSessao, sessaoAtual, sessaoDaAba } from '../sessao/armazenamento'
import { registrarResposta, registrarSemResposta } from './conexao'

/** Cabeçalho pelo qual toda resposta autenticada devolve um token novo. */
export const CABECALHO_DO_TOKEN_RENOVADO = 'X-Ecrx-Caixa-Token'

/**
 * Resposta de erro da API, já lida.
 *
 * O servidor responde todo erro no formato Problem Details: status, título e detalhe, mais a
 * propriedade campos quando o pedido falhou na validação, com a mensagem por campo. Os status
 * têm significado fixo para a tela: 400 é corrigir o que se digitou, 401 é sessão que não vale
 * mais, 403 é operação que o perfil não alcança, 409 é estado que mudou e precisa ser recarregado,
 * e 429, só no login, é esperar antes de tentar de novo.
 */
export class ErroDaApi extends Error {
  readonly status: number
  readonly titulo: string
  readonly detalhe: string | undefined
  readonly campos: Record<string, string>

  constructor(
    status: number,
    titulo: string,
    detalhe: string | undefined,
    campos: Record<string, string>,
  ) {
    super(detalhe ?? titulo)
    this.name = 'ErroDaApi'
    this.status = status
    this.titulo = titulo
    this.detalhe = detalhe
    this.campos = campos
  }
}

/**
 * A chamada ficou sem resposta da aplicação: sem rede, o servidor fora do ar, o proxy sem a
 * aplicação atrás dele ou o tempo-limite esgotado. O pedido pode ter chegado e gravado; quem repete
 * precisa do mesmo id, ou de conferir antes.
 */
export class SemConexao extends Error {
  constructor() {
    super('Sem conexão com o servidor')
    this.name = 'SemConexao'
  }
}

/**
 * Quem chamou desistiu da chamada antes da resposta, como na leitura do catálogo que demora. Não diz
 * nada sobre o servidor: o aparelho continua com servidor, e o pedido pode ter chegado e ser atendido.
 */
export class ChamadaInterrompida extends Error {
  constructor() {
    super('A chamada foi interrompida por quem a fez')
    this.name = 'ChamadaInterrompida'
  }
}

/** Uma resposta iniciada em outra sessão não pode entregar dados nem renovar o token. */
export class SessaoAlterada extends Error {
  constructor() {
    super('A sessão mudou durante a requisição')
    this.name = 'SessaoAlterada'
  }
}

/**
 * Quanto a chamada espera o começo da resposta antes de dar o servidor como fora. Pelo proxy, a
 * resposta comum sai em menos de um quinto de segundo; com a aplicação parada, ele segura o pedido
 * por até um minuto e meio, e o balcão não pode esperar isso para passar a vender pela fila.
 */
export const TEMPO_LIMITE = 8_000

/**
 * Para a chamada cujo servidor espera um terceiro, como o provedor do Pix ou a consulta de senhas
 * vazadas, e para o lote da fila, que leva até cem gestos: com o limite curto, elas dariam o
 * servidor como fora enquanto ele ainda trabalha.
 */
export const TEMPO_LIMITE_LONGO = 45_000

export type OpcoesDaChamada = {
  metodo?: 'GET' | 'POST' | 'PUT' | 'DELETE'
  /**
   * Vai como JSON. Um FormData vai como multipart, com a fronteira que o próprio navegador escreve no
   * cabeçalho: é o caso da foto do catálogo, que em base64 dentro do JSON pesaria um terço a mais.
   */
  corpo?: unknown
  /** Para a tela desistir de uma chamada longa; a desistência vira {@link ChamadaInterrompida}. */
  sinal?: AbortSignal
  /** Falso só no login, que ainda não tem token para enviar. */
  autenticado?: boolean
  /** Em milissegundos; sem ele, {@link TEMPO_LIMITE}. */
  tempoLimite?: number
  /**
   * Verdadeiro na rota que responde um arquivo, como o resumo mensal: a chamada devolve o Blob da
   * resposta em vez de ler JSON. O token, a renovação, o prazo e a guarda de sessão são os mesmos, e o
   * erro continua chegando em Problem Details.
   */
  comoArquivo?: boolean
}

/**
 * Faz uma chamada à API e devolve o corpo da resposta já lido.
 *
 * Toda resposta autenticada traz um token novo no cabeçalho, e é ele que a próxima requisição
 * envia: a validade do token conta do último contato com o servidor, não do login, e é isso que
 * dá ao aplicativo a janela inteira de resistência sem rede. A troca acontece aqui, uma vez, para
 * nenhuma tela precisar lembrar disso.
 */
export async function chamarApi<T>(caminho: string, opcoes: OpcoesDaChamada = {}): Promise<T> {
  const cabecalhos = new Headers()
  const multipart = opcoes.corpo instanceof FormData
  if (opcoes.corpo !== undefined && !multipart) cabecalhos.set('Content-Type', 'application/json')
  const autenticado = opcoes.autenticado ?? true
  const sessao = autenticado ? sessaoAtual() : null
  if (autenticado && sessao !== sessaoDaAba()) throw new SessaoAlterada()
  // A Conta pode mudar em outra aba entre a guarda acima e esta leitura. A chave da sessão
  // capturada impede enviar o token da nova Conta numa chamada iniciada pela aba antiga.
  const token = autenticado && sessao ? lerTokenDaSessao(sessao) : null
  if (autenticado && sessao && !token) throw new SessaoAlterada()
  if (autenticado && token) cabecalhos.set('Authorization', `Bearer ${token}`)

  // O prazo vale até o cabeçalho da resposta: a aplicação só responde depois de gravar, e o corpo
  // que demora a chegar já é de uma resposta.
  const prazo = new AbortController()
  const relogio = setTimeout(() => prazo.abort(), opcoes.tempoLimite ?? TEMPO_LIMITE)
  const desistir = () => prazo.abort()
  opcoes.sinal?.addEventListener('abort', desistir)
  let resposta: Response
  try {
    if (opcoes.sinal?.aborted) throw new ChamadaInterrompida()
    resposta = await fetch(caminho, {
      method: opcoes.metodo ?? 'GET',
      headers: cabecalhos,
      body: opcoes.corpo === undefined ? undefined
        : multipart ? opcoes.corpo as FormData : JSON.stringify(opcoes.corpo),
      signal: prazo.signal,
    })
  } catch {
    // A desistência de quem chamou não é falta de servidor, e o aparelho não passa a operar pela fila.
    if (opcoes.sinal?.aborted) throw new ChamadaInterrompida()
    registrarSemResposta()
    throw new SemConexao()
  } finally {
    clearTimeout(relogio)
    opcoes.sinal?.removeEventListener('abort', desistir)
  }
  if (respostaDoProxySemAplicacao(resposta)) {
    registrarSemResposta()
    throw new SemConexao()
  }
  registrarResposta()

  const exigirSessaoDaChamada = () => {
    if (autenticado && sessaoAtual() !== sessao) throw new SessaoAlterada()
  }
  exigirSessaoDaChamada()
  const tokenRenovado = resposta.headers.get(CABECALHO_DO_TOKEN_RENOVADO)
  if (autenticado && sessao && tokenRenovado) renovarTokenDaSessao(sessao, tokenRenovado)

  if (!resposta.ok) {
    const erro = await lerErro(resposta)
    exigirSessaoDaChamada()
    throw erro
  }
  if (resposta.status === 204) return undefined as T
  if (opcoes.comoArquivo) {
    const arquivo = await resposta.blob()
    exigirSessaoDaChamada()
    return arquivo as T
  }
  const corpo = (await resposta.json()) as T
  exigirSessaoDaChamada()
  return corpo
}

/**
 * O 502, o 503 e o 504 que o proxy devolve quando a aplicação não está atrás dele. A aplicação
 * também responde 503, no Pix e no registro de remoções, mas sempre em Problem Details: esse é
 * resposta dela, e a tela mostra o detalhe.
 */
function respostaDoProxySemAplicacao(resposta: Response): boolean {
  if (resposta.status !== 502 && resposta.status !== 503 && resposta.status !== 504) return false
  return !(resposta.headers.get('Content-Type') ?? '').includes('application/problem+json')
}

type ProblemDetails = {
  title?: string
  detail?: string
  campos?: Record<string, string>
}

async function lerErro(resposta: Response): Promise<ErroDaApi> {
  // O 401 de credencial recusada e o de token recusado vêm sem corpo; o resto é Problem Details.
  let corpo: ProblemDetails = {}
  try {
    corpo = (await resposta.json()) as ProblemDetails
  } catch {
    corpo = {}
  }
  return new ErroDaApi(
    resposta.status,
    corpo.title ?? `Erro ${resposta.status}`,
    corpo.detail,
    corpo.campos ?? {},
  )
}
