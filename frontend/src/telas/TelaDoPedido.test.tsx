import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cadastro, type Produto } from '../api/cadastro'
import { caixa } from '../api/caixa'
import { ErroDaApi, SemConexao } from '../api/cliente'
import { registrarResposta } from '../api/conexao'
import { pedidos, type RascunhoDoPedido } from '../api/pedidos'
import { vendas } from '../api/vendas'
import { SessaoContext } from '../sessao/contexto'
import type { Identidade } from '../sessao/Identidade'
import { ContextoDoShellReact } from '../shell/ContextoDoShell'
import type { AvisoDoPedido } from './TelaDoPedido'
import { TelaDoPedido } from './TelaDoPedido'

const aberta = {
  id: 'sessao-1', usuarioId: 'usuario-1', valorAbertura: 0, valorFechamentoEsperado: 0,
  valorFechamentoContado: null, diferenca: null, abertaEm: '2026-12-02T12:00:00Z',
  fechadaEm: null, status: 'ABERTA' as const,
}

function produto(id: string, nome: string, preco: number, unidade: string | null): Produto {
  return { id, versao: 1, tipo: 'PRODUTO', nome, preco, codigo: null, categoria: null, unidade, atributos: {} }
}

const xbacon = produto('p-xbacon', 'X-Bacon', 25, 'un')
const queijo = produto('p-queijo', 'Queijo minas', 59.9, 'kg')
const refri = produto('p-refri', 'Refrigerante lata', 6, null)

const PEDIDO = 'Oi, aqui é a Joana, (11) 99999-8888\nquero 2 xbacon sem cebola, 300g de queijo e 1 pastel de palmito'

/**
 * Na ordem alfabética do catálogo enviado: 1 é o queijo, 2 o refrigerante e 3 o X-Bacon. Sem o campo dos
 * avisos, como respondia o servidor antes dele: a falta vale como nenhum aviso, e os itens vêm marcados.
 */
const RASCUNHO: RascunhoDoPedido = {
  itens: [
    { posicao: 3, quantidade: 2, trecho: '2 xbacon sem cebola', pendencias: [] },
    { posicao: 1, quantidade: 0.3, trecho: '300g de queijo', pendencias: [] },
  ],
  naoAchados: [{ trecho: '1 pastel de palmito' }],
  limiteAtingido: false,
}

/** As frases que o servidor põe no item cujo trecho não o confirma. */
const FORA_DO_PEDIDO = 'O trecho não está assim no pedido.'
const NOME_DIFERENTE = 'O trecho não se parece com o nome do item.'

const USO = { ligado: true, teto: 50, restantesHoje: 49, voltaEm: '2026-12-03' }

const SO_LEITURA: Partial<Identidade> = {
  plano: 'COMPLETO', situacaoDoPlano: 'SOMENTE_LEITURA', vencimentoDoPlano: '2026-09-15',
  inicioDaSuspensao: '2026-09-19',
}

/** A tela Vender dos testes: só mostra o aviso que a comanda criada trouxe. */
function VenderDeTeste() {
  const aviso = (useLocation().state as { avisoDoPedido?: AvisoDoPedido } | null)?.avisoDoPedido
  return <p>No Vender. {aviso ? `${aviso.tipo}: ${aviso.texto}` : 'Sem aviso.'}</p>
}

const definirVendaAberta = vi.fn()

function mostrar(extra: Partial<Identidade> = {}) {
  render(<MemoryRouter initialEntries={['/vender/pedido']}><SessaoContext.Provider value={{
    identidade: { usuarioId: 'usuario-1', nome: 'Ana', perfil: 'OPERADOR', contaId: 'conta-1',
      nomeNegocio: 'Lanchonete Aurora', estoqueHabilitado: false, ...extra },
    entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><ContextoDoShellReact.Provider value={{ definirFaixa: vi.fn(), definirVendaAberta, relerOCaixa: vi.fn() }}>
    <Routes>
      <Route path="/vender/pedido" element={<TelaDoPedido />} />
      <Route path="/vender" element={<VenderDeTeste />} />
    </Routes>
  </ContextoDoShellReact.Provider></SessaoContext.Provider></MemoryRouter>)
}

async function lerOPedido(texto = PEDIDO) {
  fireEvent.change(await screen.findByLabelText('Texto do pedido'), { target: { value: texto } })
  fireEvent.click(screen.getByRole('button', { name: 'Ler o pedido' }))
  await screen.findByRole('heading', { name: 'Conferência' })
}

function linhaDe(nome: string): HTMLElement {
  return screen.getByRole('checkbox', { name: `Incluir ${nome}` }).closest('li') as HTMLElement
}

beforeEach(() => {
  registrarResposta()
  definirVendaAberta.mockReset()
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue(aberta)
  vi.spyOn(cadastro, 'produtos').mockResolvedValue([xbacon, queijo, refri])
  vi.spyOn(pedidos, 'uso').mockResolvedValue(USO)
  vi.spyOn(pedidos, 'lerTexto').mockResolvedValue(RASCUNHO)
})
afterEach(() => {
  vi.restoreAllMocks()
  localStorage.clear()
  sessionStorage.clear()
})

describe('leitura do pedido colado', () => {
  it('manda o texto e o catálogo só com nome e unidade, e a conferência mostra item, preço, quantidade e trecho', async () => {
    mostrar()
    expect(await screen.findByText('49 leituras restantes hoje.')).toBeInTheDocument()

    await lerOPedido()

    expect(pedidos.lerTexto).toHaveBeenCalledWith(PEDIDO, [
      { nome: 'Queijo minas', unidade: 'kg' }, { nome: 'Refrigerante lata', unidade: null },
      { nome: 'X-Bacon', unidade: 'un' }], expect.any(AbortSignal))
    const bacon = linhaDe('X-Bacon')
    expect(within(bacon).getByText('X-Bacon')).toBeInTheDocument()
    expect(within(bacon).getByLabelText('Quantidade (un)')).toHaveValue('2')
    expect(within(bacon).getByText('No pedido: 2 xbacon sem cebola')).toBeInTheDocument()
    expect(within(bacon).getByText(/Subtotal: R\$\s50,00/)).toBeInTheDocument()
    expect(within(linhaDe('Queijo minas')).getByLabelText('Quantidade (kg)')).toHaveValue('0,3')
    expect(within(linhaDe('Queijo minas')).getByText(/Subtotal: R\$\s17,97/)).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Não achados no catálogo' })).toBeInTheDocument()
    expect(screen.getByText('1 pastel de palmito')).toBeInTheDocument()
    expect(screen.getByText(/Total da comanda: R\$\s67,97/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Criar comanda com 2 itens' })).toBeEnabled()
    expect(screen.queryByLabelText('Texto do pedido')).not.toBeInTheDocument()
  })

  it('enquanto há conferência, o aplicativo não oferece a versão nova, que a apagaria', async () => {
    mostrar()
    await screen.findByLabelText('Texto do pedido')
    expect(definirVendaAberta).not.toHaveBeenCalledWith(true)

    await lerOPedido()

    // O aviso ao Shell sai de um efeito, que pode rodar depois de o título da conferência aparecer.
    await waitFor(() => expect(definirVendaAberta).toHaveBeenLastCalledWith(true))
  })

  it('a quantidade pendente impede incluir até ser corrigida, com a frase da venda', async () => {
    vi.mocked(pedidos.lerTexto).mockResolvedValue({ itens: [
      { posicao: 3, quantidade: null, trecho: 'uns xbacon', pendencias: ['Informe a quantidade.'] },
    ], naoAchados: [], limiteAtingido: false })
    mostrar()
    await lerOPedido()

    const incluir = screen.getByRole('checkbox', { name: 'Incluir X-Bacon' })
    const quantidade = within(linhaDe('X-Bacon')).getByLabelText('Quantidade (un)')
    expect(incluir).not.toBeChecked()
    expect(incluir).toBeDisabled()
    expect(quantidade).toHaveAccessibleDescription('Informe a quantidade.')
    expect(screen.getByRole('button', { name: 'Criar comanda com 0 itens' })).toBeDisabled()

    fireEvent.change(quantidade, { target: { value: '1,5' } })
    expect(quantidade).toHaveAccessibleDescription('O produto X-Bacon é vendido por unidade e só aceita quantidade inteira.')
    expect(quantidade).toHaveAttribute('aria-invalid', 'true')

    fireEvent.change(quantidade, { target: { value: '3' } })
    expect(incluir).toBeChecked()
    expect(incluir).toBeEnabled()
    expect(screen.getByRole('button', { name: 'Criar comanda com 1 item' })).toBeEnabled()
  })

  it('o item com aviso vem desmarcado, com a frase ligada à caixa, e entra na comanda com um toque, sem editar', async () => {
    vi.mocked(pedidos.lerTexto).mockResolvedValue({ itens: [
      { posicao: 3, quantidade: 2, trecho: '2 xbacon sem cebola', pendencias: [], avisos: [NOME_DIFERENTE] },
      { posicao: 1, quantidade: 0.3, trecho: '300g de queijo', pendencias: [], avisos: [] },
    ], naoAchados: [], limiteAtingido: false })
    vi.spyOn(vendas, 'iniciar').mockResolvedValue({ id: 'venda-9' })
    const lancar = vi.spyOn(vendas, 'adicionarItem').mockResolvedValue({ id: 'item' })
    mostrar()
    await lerOPedido()

    expect(screen.getByText(/o que tem aviso vem desmarcado, para conferir no pedido/)).toBeInTheDocument()
    const bacon = linhaDe('X-Bacon')
    const incluir = within(bacon).getByRole('checkbox', { name: 'Incluir X-Bacon' })
    expect(incluir).not.toBeChecked()
    expect(incluir).toBeEnabled()
    expect(incluir).toHaveAccessibleDescription(NOME_DIFERENTE)
    expect(within(bacon).getByText(NOME_DIFERENTE)).toBeInTheDocument()
    // O aviso não é pendência: a quantidade continua, sem erro, e o subtotal aparece.
    expect(within(bacon).getByLabelText('Quantidade (un)')).toHaveValue('2')
    expect(within(bacon).getByLabelText('Quantidade (un)')).toHaveAttribute('aria-invalid', 'false')
    expect(within(bacon).getByText(/Subtotal: R\$\s50,00/)).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Incluir Queijo minas' })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'Incluir Queijo minas' })).not.toHaveAccessibleDescription()
    expect(screen.getByText(/Total da comanda: R\$\s17,97/)).toBeInTheDocument()

    fireEvent.click(incluir)
    expect(incluir).toBeChecked()
    expect(screen.getByText(/Total da comanda: R\$\s67,97/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Criar comanda com 2 itens' }))

    await screen.findByText(/^No Vender\. sucesso:/)
    expect(lancar).toHaveBeenCalledTimes(2)
    expect(lancar).toHaveBeenNthCalledWith(1, 'venda-9', 'p-xbacon', 2, 0, expect.any(String))
    expect(lancar).toHaveBeenNthCalledWith(2, 'venda-9', 'p-queijo', 0.3, 0, expect.any(String))
  })

  it('o item com aviso e pendência só se liga depois da correção, e continua desmarcado e com o aviso', async () => {
    vi.mocked(pedidos.lerTexto).mockResolvedValue({ itens: [
      { posicao: 3, quantidade: null, trecho: 'uns xbacon', pendencias: ['Informe a quantidade.'],
        avisos: [FORA_DO_PEDIDO, NOME_DIFERENTE] },
    ], naoAchados: [], limiteAtingido: false })
    mostrar()
    await lerOPedido()

    const incluir = screen.getByRole('checkbox', { name: 'Incluir X-Bacon' })
    const quantidade = within(linhaDe('X-Bacon')).getByLabelText('Quantidade (un)')
    expect(incluir).toBeDisabled()
    expect(incluir).toHaveAccessibleDescription(`${FORA_DO_PEDIDO} ${NOME_DIFERENTE}`)
    expect(quantidade).toHaveAccessibleDescription('Informe a quantidade.')

    fireEvent.change(quantidade, { target: { value: '3' } })
    expect(incluir).toBeEnabled()
    expect(incluir).not.toBeChecked()
    expect(incluir).toHaveAccessibleDescription(`${FORA_DO_PEDIDO} ${NOME_DIFERENTE}`)
    expect(screen.getByRole('button', { name: 'Criar comanda com 0 itens' })).toBeDisabled()

    fireEvent.click(incluir)
    expect(screen.getByRole('button', { name: 'Criar comanda com 1 item' })).toBeEnabled()
  })

  it('cria a comanda pelos gestos da venda, com o id de cada item, e volta ao Vender com o aviso', async () => {
    vi.spyOn(vendas, 'iniciar').mockResolvedValue({ id: 'venda-9' })
    const lancar = vi.spyOn(vendas, 'adicionarItem').mockResolvedValue({ id: 'item' })
    mostrar()
    await lerOPedido()

    fireEvent.click(screen.getByRole('button', { name: 'Criar comanda com 2 itens' }))

    expect(await screen.findByText('No Vender. sucesso: Comanda do pedido criada com 2 itens. Ela está em Vendas deste caixa,'
      + ' para retomar.')).toBeInTheDocument()
    expect(vendas.iniciar).toHaveBeenCalledWith('sessao-1', expect.any(String))
    expect(lancar).toHaveBeenCalledTimes(2)
    expect(lancar).toHaveBeenNthCalledWith(1, 'venda-9', 'p-xbacon', 2, 0, expect.any(String))
    expect(lancar).toHaveBeenNthCalledWith(2, 'venda-9', 'p-queijo', 0.3, 0, expect.any(String))
    expect(lancar.mock.calls[0][4]).not.toBe(lancar.mock.calls[1][4])
    await waitFor(() => expect(definirVendaAberta).toHaveBeenLastCalledWith(false))
  })

  it('o item desmarcado e o não achado ficam fora da comanda', async () => {
    vi.spyOn(vendas, 'iniciar').mockResolvedValue({ id: 'venda-9' })
    const lancar = vi.spyOn(vendas, 'adicionarItem').mockResolvedValue({ id: 'item' })
    mostrar()
    await lerOPedido()

    fireEvent.click(screen.getByRole('checkbox', { name: 'Incluir Queijo minas' }))
    expect(screen.getByText(/Total da comanda: R\$\s50,00/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Criar comanda com 1 item' }))

    await screen.findByText(/^No Vender\./)
    expect(lancar).toHaveBeenCalledOnce()
    expect(lancar).toHaveBeenCalledWith('venda-9', 'p-xbacon', 2, 0, expect.any(String))
  })

  it('a falha no meio deixa continuar a criação, que lança só o que falta e com o mesmo id', async () => {
    vi.spyOn(vendas, 'iniciar').mockResolvedValue({ id: 'venda-9' })
    const lancar = vi.spyOn(vendas, 'adicionarItem')
      .mockResolvedValueOnce({ id: 'item-1' })
      .mockRejectedValueOnce(new SemConexao())
      .mockResolvedValue({ id: 'item-2' })
    mostrar()
    await lerOPedido()

    fireEvent.click(screen.getByRole('button', { name: 'Criar comanda com 2 itens' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('O servidor não respondeu. A comanda foi começada com 1'
      + ' de 2 itens. Toque em Continuar a criação para lançar o que falta; o item já lançado não se repete.')
    expect(within(linhaDe('Queijo minas')).getByLabelText('Quantidade (kg)')).toBeDisabled()
    const idDoQueijo = lancar.mock.calls[1][4]

    fireEvent.click(screen.getByRole('button', { name: 'Continuar a criação' }))

    await screen.findByText(/^No Vender\. sucesso:/)
    expect(vendas.iniciar).toHaveBeenCalledOnce()
    expect(lancar).toHaveBeenCalledTimes(3)
    expect(lancar).toHaveBeenLastCalledWith('venda-9', 'p-queijo', 0.3, 0, idDoQueijo)
  })

  it('a recusa do início não cria nada e diz por quê', async () => {
    vi.spyOn(vendas, 'iniciar').mockRejectedValue(new ErroDaApi(409, 'Conflito',
      'Este caixa já foi fechado e não aceita venda nova; abra um caixa antes de vender.', {}))
    const lancar = vi.spyOn(vendas, 'adicionarItem')
    mostrar()
    await lerOPedido()

    fireEvent.click(screen.getByRole('button', { name: 'Criar comanda com 2 itens' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Este caixa já foi fechado e não aceita venda nova')
    expect(lancar).not.toHaveBeenCalled()
  })

  it('o texto colado não fica no armazenamento do aparelho', async () => {
    vi.spyOn(vendas, 'iniciar').mockResolvedValue({ id: 'venda-9' })
    vi.spyOn(vendas, 'adicionarItem').mockResolvedValue({ id: 'item' })
    mostrar()
    await lerOPedido()
    fireEvent.click(screen.getByRole('button', { name: 'Criar comanda com 2 itens' }))
    await screen.findByText(/^No Vender\./)

    const guardado = JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage })
    expect(guardado).not.toContain('Joana')
    expect(guardado).not.toContain('xbacon')
    expect(guardado).not.toContain('palmito')
  })

  it('a leitura que não acha nada deixa o texto no campo e diz o que fazer', async () => {
    vi.mocked(pedidos.lerTexto).mockResolvedValue({ itens: [], naoAchados: [], limiteAtingido: false })
    mostrar()
    fireEvent.change(await screen.findByLabelText('Texto do pedido'), { target: { value: 'bom dia' } })
    fireEvent.click(screen.getByRole('button', { name: 'Ler o pedido' }))

    expect(await screen.findByText('A leitura não achou nenhum item no texto. Confira se colou o pedido, ou lance os'
      + ' itens à mão no Vender.')).toBeInTheDocument()
    expect(screen.getByLabelText('Texto do pedido')).toHaveValue('bom dia')
  })

  it('a recusa do servidor aparece como veio, como o limite do dia', async () => {
    vi.mocked(pedidos.lerTexto).mockRejectedValue(new ErroDaApi(429, 'Too Many Requests',
      'A Conta já fez as 50 leituras de pedido de hoje. A leitura volta amanhã, 03/12/2026.', {}))
    mostrar()
    fireEvent.change(await screen.findByLabelText('Texto do pedido'), { target: { value: PEDIDO } })
    fireEvent.click(screen.getByRole('button', { name: 'Ler o pedido' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('A Conta já fez as 50 leituras de pedido de hoje.')
  })

  it('o texto acima de 2.000 caracteres mostra o limite no campo e não vai ao servidor', async () => {
    mostrar()
    const campo = await screen.findByLabelText('Texto do pedido')
    fireEvent.change(campo, { target: { value: 'a'.repeat(2_001) } })

    expect(campo).toHaveAccessibleDescription('O texto tem 2.001 caracteres; o limite é 2.000. Cole só a parte do pedido.')
    expect(screen.getByRole('button', { name: 'Ler o pedido' })).toBeDisabled()
    expect(pedidos.lerTexto).not.toHaveBeenCalled()
  })

  it('com o catálogo acima de 300 itens, vão 300, os parecidos primeiro, e a conferência avisa do corte', async () => {
    const muitos = Array.from({ length: 320 }, (_, indice) =>
      produto(`p-${indice}`, `Biscoito ${String(indice).padStart(3, '0')}`, 2, 'un'))
    vi.mocked(cadastro.produtos).mockResolvedValue([...muitos, xbacon])
    mostrar()
    await lerOPedido('2 x-bacon')

    const enviados = vi.mocked(pedidos.lerTexto).mock.calls[0][1]
    expect(enviados).toHaveLength(300)
    expect(enviados[0]).toEqual({ nome: 'X-Bacon', unidade: 'un' })
    expect(screen.getByText(/O catálogo tem 321 itens ativos, e a leitura recebeu 300/)).toBeInTheDocument()
  })

  it('sem o caixa aberto, manda abrir o caixa e não pergunta nada ao servidor da leitura', async () => {
    vi.mocked(caixa.abertaDoOperadorAtual).mockResolvedValue(undefined)
    mostrar()

    expect(await screen.findByText('Abra o seu caixa para ler um pedido.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Ir ao caixa' })).toHaveAttribute('href', '/caixa')
    expect(screen.queryByLabelText('Texto do pedido')).not.toBeInTheDocument()
    expect(pedidos.uso).not.toHaveBeenCalled()
  })

  it('com a Conta só leitura, não oferece a leitura', async () => {
    mostrar(SO_LEITURA)

    expect(await screen.findByText('Com a Conta só leitura, vender volta depois do pagamento do plano.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Texto do pedido')).not.toBeInTheDocument()
    expect(pedidos.uso).not.toHaveBeenCalled()
  })

  it('com o recurso desligado no servidor, diz para lançar à mão', async () => {
    vi.mocked(pedidos.uso).mockResolvedValue({ ...USO, ligado: false })
    mostrar()

    expect(await screen.findByText('A leitura do pedido não está disponível neste servidor. Lance os itens à mão no'
      + ' Vender.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Texto do pedido')).not.toBeInTheDocument()
  })

  it('com as leituras do dia esgotadas, o botão fica desligado e diz quando volta', async () => {
    vi.mocked(pedidos.uso).mockResolvedValue({ ...USO, restantesHoje: 0 })
    mostrar()
    fireEvent.change(await screen.findByLabelText('Texto do pedido'), { target: { value: PEDIDO } })

    expect(await screen.findByText('As 50 leituras de hoje já foram usadas. A leitura volta amanhã.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ler o pedido' })).toBeDisabled()
  })
})
