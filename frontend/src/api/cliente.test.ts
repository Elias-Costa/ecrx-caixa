import { describe, expect, it, vi } from 'vitest'
import { fixarSessaoDaAba, gravarToken, lerToken, sessaoAtual } from '../sessao/armazenamento'
import { CABECALHO_DO_TOKEN_RENOVADO, ChamadaInterrompida, chamarApi, ErroDaApi, SemConexao, SessaoAlterada, TEMPO_LIMITE } from './cliente'
import { estadoDaConexao } from './conexao'

function respostaJson(status: number, corpo: unknown, cabecalhos: Record<string, string> = {}) {
  return new Response(JSON.stringify(corpo), {
    status,
    headers: { 'Content-Type': 'application/json', ...cabecalhos },
  })
}

describe('chamarApi', () => {
  it('envia o token guardado como Bearer e devolve o corpo lido', async () => {
    gravarToken('token-guardado')
    const fetchFalso = vi.fn().mockResolvedValue(respostaJson(200, { nome: 'Aurora' }))
    vi.stubGlobal('fetch', fetchFalso)

    const corpo = await chamarApi<{ nome: string }>('/api/auth/eu')

    expect(corpo).toEqual({ nome: 'Aurora' })
    const [caminho, opcoes] = fetchFalso.mock.calls[0] as [string, RequestInit]
    expect(caminho).toBe('/api/auth/eu')
    expect(new Headers(opcoes.headers).get('Authorization')).toBe('Bearer token-guardado')
  })

  it('substitui o token guardado pelo que a resposta devolve no cabeçalho', async () => {
    gravarToken('token-antigo')
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(respostaJson(200, {}, { [CABECALHO_DO_TOKEN_RENOVADO]: 'token-novo' })),
    )

    await chamarApi('/api/auth/eu')

    expect(lerToken()).toBe('token-novo')
  })

  it('resposta antiga da Conta A não troca o token nem entrega dados à Conta B', async () => {
    let responder!: (resposta: Response) => void
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(new Promise<Response>((resolve) => { responder = resolve })))
    gravarToken('token-conta-a')
    const chamada = chamarApi<{ segredo: string }>('/api/vendas')

    gravarToken('token-conta-b')
    responder(respostaJson(200, { segredo: 'da conta A' }, {
      [CABECALHO_DO_TOKEN_RENOVADO]: 'token-conta-a-renovado',
    }))

    await expect(chamada).rejects.toBeInstanceOf(SessaoAlterada)
    expect(lerToken()).toBe('token-conta-b')
  })

  it('aba antiga não envia o token da Conta que entrou em outra aba', async () => {
    gravarToken('token-conta-a')
    const sessaoA = sessaoAtual()!
    gravarToken('token-conta-b')
    fixarSessaoDaAba(sessaoA)
    const fetchFalso = vi.fn()
    vi.stubGlobal('fetch', fetchFalso)

    await expect(chamarApi('/api/vendas')).rejects.toBeInstanceOf(SessaoAlterada)
    expect(fetchFalso).not.toHaveBeenCalled()
    expect(lerToken()).toBe('token-conta-b')
  })

  it('troca de Conta durante a leitura da sessão não envia o novo token pela aba antiga', async () => {
    gravarToken('token-conta-a')
    const sessaoA = sessaoAtual()!
    const fetchFalso = vi.fn()
    vi.stubGlobal('fetch', fetchFalso)
    const leituraOriginal = Storage.prototype.getItem
    let trocou = false
    const leitura = vi.spyOn(Storage.prototype, 'getItem').mockImplementation(function (this: Storage, chave: string) {
      if (!trocou && this === sessionStorage && chave === 'ecrx-caixa.sessao-na-aba') {
        trocou = true
        gravarToken('token-conta-b')
        fixarSessaoDaAba(sessaoA)
      }
      return leituraOriginal.call(this, chave)
    })

    try {
      await expect(chamarApi('/api/vendas')).rejects.toBeInstanceOf(SessaoAlterada)
      expect(fetchFalso).not.toHaveBeenCalled()
      expect(lerToken()).toBe('token-conta-b')
    } finally {
      leitura.mockRestore()
    }
  })

  it('duas respostas da mesma sessão podem renovar o token sem se invalidar', async () => {
    let responderPrimeira!: (resposta: Response) => void
    let responderSegunda!: (resposta: Response) => void
    vi.stubGlobal('fetch', vi.fn()
      .mockReturnValueOnce(new Promise<Response>((resolve) => { responderPrimeira = resolve }))
      .mockReturnValueOnce(new Promise<Response>((resolve) => { responderSegunda = resolve })))
    gravarToken('token-inicial')
    const primeira = chamarApi('/api/auth/eu')
    const segunda = chamarApi('/api/produtos')

    responderPrimeira(respostaJson(200, {}, { [CABECALHO_DO_TOKEN_RENOVADO]: 'token-renovado-1' }))
    await primeira
    responderSegunda(respostaJson(200, {}, { [CABECALHO_DO_TOKEN_RENOVADO]: 'token-renovado-2' }))
    await segunda

    expect(lerToken()).toBe('token-renovado-2')
  })

  it('chamada sem sessão não envia Authorization e serializa o corpo como JSON', async () => {
    const fetchFalso = vi.fn().mockResolvedValue(respostaJson(200, { token: 'abc' }))
    vi.stubGlobal('fetch', fetchFalso)

    await chamarApi('/api/auth/login', {
      metodo: 'POST',
      corpo: { email: 'a@b.c', senha: 'x' },
      autenticado: false,
    })

    const [, opcoes] = fetchFalso.mock.calls[0] as [string, RequestInit]
    expect(opcoes.method).toBe('POST')
    expect(new Headers(opcoes.headers).has('Authorization')).toBe(false)
    expect(new Headers(opcoes.headers).get('Content-Type')).toBe('application/json')
    expect(opcoes.body).toBe(JSON.stringify({ email: 'a@b.c', senha: 'x' }))
  })

  it('erro em Problem Details vira ErroDaApi com status, detalhe e campos', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        new Response(
          JSON.stringify({
            status: 400,
            title: 'Bad Request',
            detail: 'Pedido inválido',
            campos: { nome: 'não pode ser vazio' },
          }),
          { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
        ),
      ),
    )

    const falha = await chamarApi('/api/qualquer').catch((erro: unknown) => erro)

    expect(falha).toBeInstanceOf(ErroDaApi)
    const erro = falha as ErroDaApi
    expect(erro.status).toBe(400)
    expect(erro.detalhe).toBe('Pedido inválido')
    expect(erro.campos).toEqual({ nome: 'não pode ser vazio' })
  })

  it('401 sem corpo vira ErroDaApi com o status e sem campos', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))

    const falha = await chamarApi('/api/auth/login', { autenticado: false }).catch((erro: unknown) => erro)

    expect(falha).toBeInstanceOf(ErroDaApi)
    expect((falha as ErroDaApi).status).toBe(401)
    expect((falha as ErroDaApi).campos).toEqual({})
  })

  it('fetch que não chega ao servidor vira SemConexao', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))

    await expect(chamarApi('/api/auth/eu')).rejects.toBeInstanceOf(SemConexao)
  })
})

describe('chamada sem resposta', () => {
  it('a chamada que não começa a responder no tempo-limite deixa o aparelho sem servidor, e a próxima resposta desfaz', async () => {
    gravarToken('token-guardado')
    vi.useFakeTimers()
    try {
      vi.stubGlobal('fetch', vi.fn((_caminho: string, opcoes: RequestInit) => new Promise<Response>((_, rejeitar) => {
        opcoes.signal?.addEventListener('abort', () => rejeitar(new DOMException('Abortada', 'AbortError')))
      })))
      const chamada = chamarApi('/api/vendas')
      const recusada = expect(chamada).rejects.toBeInstanceOf(SemConexao)
      await vi.advanceTimersByTimeAsync(TEMPO_LIMITE - 1)
      expect(estadoDaConexao()).toBe('com-servidor')
      await vi.advanceTimersByTimeAsync(1)
      await recusada
      expect(estadoDaConexao()).toBe('sem-servidor')
    } finally {
      vi.useRealTimers()
    }

    // Qualquer resposta da aplicação, mesmo de erro, diz que ela voltou.
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(respostaJson(409, { title: 'Conflito' })))
    await expect(chamarApi('/api/vendas')).rejects.toBeInstanceOf(ErroDaApi)
    expect(estadoDaConexao()).toBe('com-servidor')
  })

  it('o 502, o 503 e o 504 do proxy são sem resposta; o 503 da aplicação, em Problem Details, é erro dela', async () => {
    gravarToken('token-guardado')
    for (const status of [502, 503, 504]) {
      vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('', { status })))
      await expect(chamarApi('/api/vendas')).rejects.toBeInstanceOf(SemConexao)
      expect(estadoDaConexao()).toBe('sem-servidor')
    }

    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      title: 'Service Unavailable', detail: 'Não foi possível confirmar a remoção da cobrança Pix. Tente cancelar de novo.',
    }), { status: 503, headers: { 'Content-Type': 'application/problem+json' } })))
    const falha = await chamarApi('/api/vendas/venda-1/cancelamento', { metodo: 'POST' }).catch((erro: unknown) => erro)
    expect(falha).toBeInstanceOf(ErroDaApi)
    expect((falha as ErroDaApi).detalhe).toMatch(/cobrança Pix/)
    expect(estadoDaConexao()).toBe('com-servidor')
  })

  it('a rota de arquivo devolve o conteúdo como veio, renova o token e lê a recusa em Problem Details', async () => {
    gravarToken('token-antigo')
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('Resumo das vendas;10/2026', {
      status: 200,
      headers: { 'Content-Type': 'text/csv;charset=UTF-8', [CABECALHO_DO_TOKEN_RENOVADO]: 'token-novo' },
    })))

    const arquivo = await chamarApi<Blob>('/api/relatorios/resumo-mensal?mes=2026-10', { comoArquivo: true })

    expect(await arquivo.text()).toBe('Resumo das vendas;10/2026')
    expect(lerToken()).toBe('token-novo')

    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      title: 'Bad Request', detail: 'O mês 11/2026 ainda não terminou. Escolha um mês anterior.',
    }), { status: 400, headers: { 'Content-Type': 'application/problem+json' } })))

    const falha = await chamarApi<Blob>('/api/relatorios/resumo-mensal?mes=2026-11', { comoArquivo: true })
      .catch((erro: unknown) => erro)
    expect(falha).toBeInstanceOf(ErroDaApi)
    expect((falha as ErroDaApi).detalhe).toBe('O mês 11/2026 ainda não terminou. Escolha um mês anterior.')
  })

  it('o FormData vai como multipart, com o cabeçalho que o navegador escreve, e não como JSON', async () => {
    gravarToken('token-guardado')
    const fetchFalso = vi.fn().mockResolvedValue(respostaJson(200, { itens: [] }))
    vi.stubGlobal('fetch', fetchFalso)
    const corpo = new FormData()
    corpo.append('foto', new Blob([new Uint8Array([0xff, 0xd8, 0xff])], { type: 'image/jpeg' }), 'catalogo.jpg')

    await chamarApi('/api/importacao/foto', { metodo: 'POST', corpo })

    const [, opcoes] = fetchFalso.mock.calls[0] as [string, RequestInit]
    expect(opcoes.body).toBe(corpo)
    expect(new Headers(opcoes.headers).get('Content-Type')).toBeNull()
    expect(new Headers(opcoes.headers).get('Authorization')).toBe('Bearer token-guardado')
  })

  it('a desistência de quem chamou interrompe a espera sem deixar o aparelho sem servidor', async () => {
    vi.stubGlobal('fetch', vi.fn((_caminho: string, opcoes: RequestInit) => new Promise<Response>((_, recusar) => {
      opcoes.signal?.addEventListener('abort', () => recusar(new DOMException('abortado', 'AbortError')))
    })))
    const desistencia = new AbortController()

    const chamada = chamarApi('/api/importacao/texto', { metodo: 'POST', corpo: { texto: 'Café' }, sinal: desistencia.signal })
    desistencia.abort()

    await expect(chamada).rejects.toBeInstanceOf(ChamadaInterrompida)
    expect(estadoDaConexao()).toBe('com-servidor')
  })

  it('o sinal já interrompido nem chega a chamar o servidor', async () => {
    const fetchFalso = vi.fn()
    vi.stubGlobal('fetch', fetchFalso)
    const desistencia = new AbortController()
    desistencia.abort()

    await expect(chamarApi('/api/importacao/uso', { sinal: desistencia.signal })).rejects.toBeInstanceOf(ChamadaInterrompida)
    expect(fetchFalso).not.toHaveBeenCalled()
    expect(estadoDaConexao()).toBe('com-servidor')
  })
})
