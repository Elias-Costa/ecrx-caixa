import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { caixa } from '../api/caixa'
import { ErroDaApi, SemConexao } from '../api/cliente'
import { fiado } from '../api/fiado'
import { vendas } from '../api/vendas'
import { moeda } from '../formatos'
import type { Identidade } from '../sessao/Identidade'
import { SessaoContext } from '../sessao/contexto'
import { TelaDeFiado } from './TelaDeFiado'

afterEach(() => { vi.restoreAllMocks(); sessionStorage.clear() })

it('operador registra recebimento parcial e vê comprovante com saldo restante', async () => {
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue({
    id: 'sessao-1', usuarioId: 'operador-1', valorAbertura: 0,
    valorFechamentoEsperado: 0, valorFechamentoContado: null, diferenca: null,
    abertaEm: '2026-09-23T12:00:00Z', fechadaEm: null, status: 'ABERTA',
  })
  vi.spyOn(fiado, 'dividas').mockResolvedValue([{ vendaId: 'venda-1', clienteId: 'cliente-1',
    nomeCliente: 'Lia', concluidoEm: '2026-09-23T12:00:00Z', saldoDevedor: 20 }])
  const receber = vi.spyOn(vendas, 'receber').mockRejectedValueOnce(new SemConexao())
    .mockResolvedValue({ id: 'recebimento-1', saldoDevedor: 13 })
  vi.spyOn(vendas, 'comprovanteDeRecebimento').mockResolvedValue({
    vendaId: 'venda-1', recebimentoId: 'recebimento-1', clienteId: 'cliente-1',
    nomeCliente: 'Lia', sessaoCaixaId: 'sessao-1', recebidoEm: '2026-09-23T12:05:00Z',
    forma: 'PIX', valor: 7, saldoApos: 13,
  })
  render(<MemoryRouter><SessaoContext.Provider value={{
    identidade: { usuarioId: 'operador-1', nome: 'Ana', perfil: 'OPERADOR',
      contaId: 'conta-1', nomeNegocio: 'Loja', estoqueHabilitado: false },
    entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><TelaDeFiado /></SessaoContext.Provider></MemoryRouter>)

  fireEvent.click(await screen.findByRole('button', { name: 'Receber' }))
  // O formulário abre depois da lista; o foco vai ao valor, para o toque em Receber ter efeito à vista.
  await waitFor(() => expect(screen.getByLabelText('Valor recebido')).toHaveFocus())
  fireEvent.change(screen.getByLabelText('Valor recebido'), { target: { value: '7' } })
  fireEvent.change(screen.getByLabelText('Forma'), { target: { value: 'PIX' } })
  fireEvent.click(screen.getByRole('button', { name: 'Registrar recebimento' }))
  await waitFor(() => expect(receber).toHaveBeenCalledTimes(1))
  const formulario = screen.getByRole('heading', { name: 'Receber de Lia' }).closest('form')!
  expect(await within(formulario).findByRole('alert')).toHaveTextContent('Sem conexão')
  fireEvent.click(screen.getByRole('button', { name: 'Registrar recebimento' }))
  await waitFor(() => expect(receber).toHaveBeenCalledTimes(2))
  expect(receber.mock.calls[0][3]).toBe(receber.mock.calls[1][3])
  const papel = await screen.findByLabelText('Comprovante de recebimento não fiscal')
  expect(papel).toHaveTextContent('Saldo da venda após recebimento: R$ 13,00')
  expect(papel).toHaveTextContent('Forma: Pix')
})

it('o Pix manual do recebimento mostra o QR do valor digitado com a chave da Conta', async () => {
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue({
    id: 'sessao-1', usuarioId: 'operador-1', valorAbertura: 0,
    valorFechamentoEsperado: 0, valorFechamentoContado: null, diferenca: null,
    abertaEm: '2026-09-23T12:00:00Z', fechadaEm: null, status: 'ABERTA',
  })
  vi.spyOn(fiado, 'dividas').mockResolvedValue([{ vendaId: 'venda-1', clienteId: 'cliente-1',
    nomeCliente: 'Lia', concluidoEm: '2026-09-23T12:00:00Z', saldoDevedor: 20 }])
  render(<MemoryRouter><SessaoContext.Provider value={{
    identidade: { usuarioId: 'operador-1', nome: 'Ana', perfil: 'OPERADOR',
      contaId: 'conta-1', nomeNegocio: 'Loja', estoqueHabilitado: false,
      chavePix: 'loja@exemplo.com', cidadePix: 'Salvador' },
    entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><TelaDeFiado /></SessaoContext.Provider></MemoryRouter>)

  fireEvent.click(await screen.findByRole('button', { name: 'Receber' }))
  fireEvent.change(screen.getByLabelText('Forma'), { target: { value: 'PIX' } })
  // Sem o valor, não há QR: o cliente pagaria qualquer quantia.
  expect(screen.queryByRole('img', { name: 'QR Pix do valor' })).not.toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Valor recebido'), { target: { value: '7' } })
  expect(screen.getByRole('img', { name: 'QR Pix do valor' })).toBeInTheDocument()
  expect(screen.getByText(/br\.gov\.bcb\.pix/)).toHaveTextContent('0116loja@exemplo.com')
  expect(screen.getByText(/br\.gov\.bcb\.pix/)).toHaveTextContent('5404' + '7.00')
})

it('o recebimento em cartão leva o NSU, exigido quando a identidade traz a exigência', async () => {
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue({
    id: 'sessao-1', usuarioId: 'operador-1', valorAbertura: 0,
    valorFechamentoEsperado: 0, valorFechamentoContado: null, diferenca: null,
    abertaEm: '2026-09-23T12:00:00Z', fechadaEm: null, status: 'ABERTA',
  })
  vi.spyOn(fiado, 'dividas').mockResolvedValue([{ vendaId: 'venda-1', clienteId: 'cliente-1',
    nomeCliente: 'Lia', concluidoEm: '2026-09-23T12:00:00Z', saldoDevedor: 20 }])
  const receber = vi.spyOn(vendas, 'receber').mockResolvedValue({ id: 'recebimento-1', saldoDevedor: 15 })
  vi.spyOn(vendas, 'comprovanteDeRecebimento').mockResolvedValue({
    vendaId: 'venda-1', recebimentoId: 'recebimento-1', clienteId: 'cliente-1',
    nomeCliente: 'Lia', sessaoCaixaId: 'sessao-1', recebidoEm: '2026-09-23T12:05:00Z',
    forma: 'CARTAO', valor: 5, saldoApos: 15,
  })
  render(<MemoryRouter><SessaoContext.Provider value={{
    identidade: { usuarioId: 'operador-1', nome: 'Ana', perfil: 'OPERADOR',
      contaId: 'conta-1', nomeNegocio: 'Loja', estoqueHabilitado: false, nsuObrigatorio: true },
    entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><TelaDeFiado /></SessaoContext.Provider></MemoryRouter>)

  fireEvent.click(await screen.findByRole('button', { name: 'Receber' }))
  expect(screen.queryByLabelText(/NSU do comprovante/)).not.toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Valor recebido'), { target: { value: '5' } })
  fireEvent.change(screen.getByLabelText('Forma'), { target: { value: 'CARTAO' } })
  const campo = screen.getByLabelText('NSU do comprovante')
  expect(campo).toBeRequired()
  fireEvent.change(campo, { target: { value: ' 778899 ' } })
  fireEvent.click(screen.getByRole('button', { name: 'Registrar recebimento' }))

  await waitFor(() => expect(receber).toHaveBeenCalledWith('venda-1', 5, 'CARTAO',
    expect.any(String), '778899'))
  // O comprovante do recebimento continua sem o NSU: o cliente já leva o da maquininha.
  expect(await screen.findByLabelText('Comprovante de recebimento não fiscal'))
    .not.toHaveTextContent('778899')
})

it('quem deve em duas vendas aparece numa linha só, com o total, e as vendas abrem ao tocar', async () => {
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue({
    id: 'sessao-1', usuarioId: 'operador-1', valorAbertura: 0,
    valorFechamentoEsperado: 0, valorFechamentoContado: null, diferenca: null,
    abertaEm: '2026-09-23T12:00:00Z', fechadaEm: null, status: 'ABERTA',
  })
  vi.spyOn(fiado, 'dividas').mockResolvedValue([
    { vendaId: 'venda-1', clienteId: 'cliente-1', nomeCliente: 'Lia',
      concluidoEm: '2026-09-23T12:00:00Z', saldoDevedor: 20.1 },
    { vendaId: 'venda-2', clienteId: 'cliente-2', nomeCliente: 'Dona Marta',
      concluidoEm: '2026-09-23T13:00:00Z', saldoDevedor: 8 },
    { vendaId: 'venda-3', clienteId: 'cliente-1', nomeCliente: 'Lia',
      concluidoEm: '2026-09-24T12:00:00Z', saldoDevedor: 0.2 },
  ])
  render(<MemoryRouter><SessaoContext.Provider value={{
    identidade: { usuarioId: 'operador-1', nome: 'Ana', perfil: 'OPERADOR',
      contaId: 'conta-1', nomeNegocio: 'Loja', estoqueHabilitado: false },
    entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><TelaDeFiado /></SessaoContext.Provider></MemoryRouter>)

  expect(await screen.findAllByText('Lia')).toHaveLength(1)
  // A soma em centavos dá 20,30 certo, onde 20.1 + 0.2 em ponto flutuante daria 20,299999.
  expect(screen.getByText(/Saldo: R\$\s20,30 em 2 vendas/)).toBeInTheDocument()
  // Dona Marta deve numa venda só, e o Receber fica na própria linha.
  expect(screen.getAllByRole('button', { name: 'Receber' })).toHaveLength(1)

  const ver = screen.getByRole('button', { name: 'Ver vendas' })
  expect(ver).toHaveAttribute('aria-expanded', 'false')
  fireEvent.click(ver)
  expect(screen.getByRole('button', { name: 'Esconder vendas' })).toHaveAttribute('aria-expanded', 'true')
  expect(screen.getAllByRole('button', { name: 'Receber' })).toHaveLength(3)
})

it('o total da Conta no topo, quem deve mais primeiro e cada venda pela data, com os dias em aberto', async () => {
  // Só o relógio é falso: as esperas da tela continuam reais.
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-11-03T15:00:00Z'))
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue(undefined)
  vi.spyOn(fiado, 'dividas').mockResolvedValue([
    { vendaId: 'venda-3', clienteId: 'cliente-1', nomeCliente: 'Lia',
      concluidoEm: '2026-11-03T13:00:00Z', saldoDevedor: 0.2 },
    { vendaId: 'venda-1', clienteId: 'cliente-1', nomeCliente: 'Lia',
      concluidoEm: '2026-10-23T12:01:00Z', saldoDevedor: 20.1 },
    { vendaId: 'venda-2', clienteId: 'cliente-2', nomeCliente: 'Dona Marta',
      concluidoEm: '2026-11-02T16:00:00Z', saldoDevedor: 8 },
    { vendaId: 'venda-4', clienteId: 'cliente-3', nomeCliente: 'Bruno',
      concluidoEm: '2026-11-03T02:30:00Z', saldoDevedor: 30 },
  ])
  try {
    render(<MemoryRouter><SessaoContext.Provider value={{
      identidade: { usuarioId: 'operador-1', nome: 'Ana', perfil: 'OPERADOR',
        contaId: 'conta-1', nomeNegocio: 'Loja', estoqueHabilitado: false },
      entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
    }}><TelaDeFiado /></SessaoContext.Provider></MemoryRouter>)

    expect(await screen.findByText(/Total em aberto/)).toHaveTextContent('Total em aberto: R$ 58,30, de 3 clientes.')
    expect(screen.getAllByRole('listitem').map((item) => item.querySelector('strong')?.textContent))
      .toEqual(['Bruno', 'Lia', 'Dona Marta'])
    // 23h30 de ontem no fuso do balcão: pela folha do calendário, já é de ontem, não de hoje.
    expect(screen.getByText('Venda de 02/11/2026, 23:30, em aberto há 1 dia.')).toBeInTheDocument()
    expect(screen.getByText('Venda de 02/11/2026, 13:00, em aberto há 1 dia.')).toBeInTheDocument()
    expect(screen.getByText(/Saldo: R\$\s20,30 em 2 vendas, a mais antiga em aberto há 11 dias\./)).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Ver vendas' }))
    const esconder = screen.getByRole('button', { name: 'Esconder vendas' })
    const vendasDaLia = document.getElementById(esconder.getAttribute('aria-controls')!)!
    expect([...vendasDaLia.querySelectorAll('li')].map((venda) => venda.querySelector('p')?.textContent)).toEqual([
      'Venda de 23/10/2026, 09:01, em aberto há 11 dias.',
      'Venda de 03/11/2026, 10:00, em aberto desde hoje.',
    ])
  } finally {
    vi.useRealTimers()
  }
})

it('a busca filtra as Vendas com saldo pelo nome do cliente e recusa o valor acima do saldo', async () => {
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue({
    id: 'sessao-1', usuarioId: 'operador-1', valorAbertura: 0,
    valorFechamentoEsperado: 0, valorFechamentoContado: null, diferenca: null,
    abertaEm: '2026-09-23T12:00:00Z', fechadaEm: null, status: 'ABERTA',
  })
  vi.spyOn(fiado, 'dividas').mockResolvedValue([
    { vendaId: 'venda-1', clienteId: 'cliente-1', nomeCliente: 'Lia',
      concluidoEm: '2026-09-23T12:00:00Z', saldoDevedor: 20 },
    { vendaId: 'venda-2', clienteId: 'cliente-2', nomeCliente: 'Dona Marta',
      concluidoEm: '2026-09-23T13:00:00Z', saldoDevedor: 8 },
  ])
  const receber = vi.spyOn(vendas, 'receber')
  render(<MemoryRouter><SessaoContext.Provider value={{
    identidade: { usuarioId: 'operador-1', nome: 'Ana', perfil: 'OPERADOR',
      contaId: 'conta-1', nomeNegocio: 'Loja', estoqueHabilitado: false },
    entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><TelaDeFiado /></SessaoContext.Provider></MemoryRouter>)

  fireEvent.change(await screen.findByLabelText('Buscar pelo nome do cliente'), { target: { value: 'marta' } })
  expect(screen.queryByText('Lia')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Receber' }))
  fireEvent.change(screen.getByLabelText('Valor recebido'), { target: { value: '8,01' } })
  fireEvent.click(screen.getByRole('button', { name: 'Registrar recebimento' }))
  const formulario = screen.getByRole('heading', { name: 'Receber de Dona Marta' }).closest('form')!
  expect(await within(formulario).findByRole('alert')).toHaveTextContent('O valor recebido passa do saldo desta venda.')
  expect(receber).not.toHaveBeenCalled()
})

function mostrarFiado() {
  render(<MemoryRouter><SessaoContext.Provider value={{
    identidade: { usuarioId: 'operador-1', nome: 'Ana', perfil: 'OPERADOR',
      contaId: 'conta-1', nomeNegocio: 'Loja', estoqueHabilitado: false },
    entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><TelaDeFiado /></SessaoContext.Provider></MemoryRouter>)
}

it('com a lista lida, sem caixa e sem dívida, a tela diz que ninguém deve e leva ao caixa', async () => {
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue(undefined)
  vi.spyOn(fiado, 'dividas').mockResolvedValue([])
  mostrarFiado()

  expect(await screen.findByText('Nenhuma venda com saldo devedor.')).toBeInTheDocument()
  expect(screen.getByText('Abra o seu caixa para registrar recebimentos.')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Ir ao caixa' })).toBeInTheDocument()
})

it('sem conexão, a tela diz que o fiado precisa de rede e não diz que ninguém deve nem que falta o caixa', async () => {
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockRejectedValue(new SemConexao())
  vi.spyOn(fiado, 'dividas').mockRejectedValue(new SemConexao())
  mostrarFiado()

  const aviso = await screen.findByRole('status')
  expect(aviso).toHaveTextContent('Sem conexão. O fiado precisa de rede para mostrar quem deve e registrar '
    + 'recebimentos. Quando a rede voltar, abra o Fiado de novo.')
  expect(aviso).toHaveClass('mensagem-info')
  // A frase da escrita sem resposta não cabe numa leitura, e o vazio seria falso.
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(screen.queryByText(/Reabra a lista/)).not.toBeInTheDocument()
  expect(screen.queryByText('Nenhuma venda com saldo devedor.')).not.toBeInTheDocument()
  expect(screen.queryByText('Abra o seu caixa para registrar recebimentos.')).not.toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Ir ao caixa' })).not.toBeInTheDocument()
  expect(screen.queryByText('Carregando...')).not.toBeInTheDocument()
})

it('a leitura recusada pelo servidor mostra a recusa, sem as frases de vazio', async () => {
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue(undefined)
  vi.spyOn(fiado, 'dividas').mockRejectedValue(new ErroDaApi(403, 'Forbidden', undefined, {}))
  mostrarFiado()

  expect(await screen.findByRole('alert')).toHaveTextContent('Seu perfil não permite esta operação.')
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
  expect(screen.queryByText('Nenhuma venda com saldo devedor.')).not.toBeInTheDocument()
  expect(screen.queryByText('Abra o seu caixa para registrar recebimentos.')).not.toBeInTheDocument()
})

it('com a Conta só leitura, a lista de quem deve continua e o Receber sai', async () => {
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue({
    id: 'sessao-1', usuarioId: 'operador-1', valorAbertura: 0,
    valorFechamentoEsperado: 0, valorFechamentoContado: null, diferenca: null,
    abertaEm: '2026-09-23T12:00:00Z', fechadaEm: null, status: 'ABERTA',
  })
  vi.spyOn(fiado, 'dividas').mockResolvedValue([{ vendaId: 'venda-1', clienteId: 'cliente-1',
    nomeCliente: 'Lia', concluidoEm: '2026-09-23T12:00:00Z', saldoDevedor: 20 }])
  const receber = vi.spyOn(vendas, 'receber')
  render(<MemoryRouter><SessaoContext.Provider value={{
    identidade: { usuarioId: 'operador-1', nome: 'Ana', perfil: 'OPERADOR',
      contaId: 'conta-1', nomeNegocio: 'Loja', estoqueHabilitado: false, plano: 'COMPLETO',
      situacaoDoPlano: 'SOMENTE_LEITURA', vencimentoDoPlano: '2026-09-15',
      inicioDaSuspensao: '2026-09-19' },
    entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><TelaDeFiado /></SessaoContext.Provider></MemoryRouter>)

  expect(await screen.findByText('Lia')).toBeInTheDocument()
  expect(screen.getByText('Com a Conta só leitura, receber fiado volta depois do pagamento do plano.'))
    .toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Receber' })).not.toBeInTheDocument()
  expect(receber).not.toHaveBeenCalled()
})

describe('Cobrar', () => {
  const ADMIN: Identidade = { usuarioId: 'admin-1', nome: 'Bia', perfil: 'ADMIN', contaId: 'conta-1',
    nomeNegocio: 'Cafeteria Aurora', estoqueHabilitado: false, chavePix: 'loja@exemplo.com', cidadePix: 'Salvador' }
  const OPERADOR: Identidade = { ...ADMIN, usuarioId: 'operador-1', nome: 'Ana', perfil: 'OPERADOR' }

  afterEach(() => {
    Reflect.deleteProperty(navigator, 'share')
    Reflect.deleteProperty(navigator, 'clipboard')
  })

  /** Lia deve em duas vendas e Dona Marta numa; sem caixa aberto, o Receber não aparece, e o Cobrar sim. */
  function mostrarComo(identidade: Identidade) {
    vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue(undefined)
    vi.spyOn(fiado, 'dividas').mockResolvedValue([
      { vendaId: 'venda-1', clienteId: 'cliente-1', nomeCliente: 'Lia',
        concluidoEm: '2026-11-25T15:00:00Z', saldoDevedor: 7 },
      { vendaId: 'venda-2', clienteId: 'cliente-2', nomeCliente: 'Dona Marta',
        concluidoEm: '2026-11-20T15:00:00Z', saldoDevedor: 8 },
      { vendaId: 'venda-3', clienteId: 'cliente-1', nomeCliente: 'Lia',
        concluidoEm: '2026-11-12T15:00:00Z', saldoDevedor: 18 },
    ])
    return render(<MemoryRouter><SessaoContext.Provider value={{
      identidade, entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
    }}><TelaDeFiado /></SessaoContext.Provider></MemoryRouter>)
  }

  async function cartaoDe(nome: string): Promise<HTMLElement> {
    return (await screen.findByText(nome)).closest('li')!
  }

  function compartilhamento(resposta: () => Promise<void>) {
    const share = vi.fn((_dados: ShareData) => resposta())
    Object.defineProperty(navigator, 'share', { value: share, configurable: true })
    return share
  }

  function areaDeTransferencia(resposta: () => Promise<void>) {
    const escrever = vi.fn(resposta)
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: escrever }, configurable: true })
    return escrever
  }

  it('aparece em cada cliente para o administrador, mesmo sem caixa aberto, e não para o operador', async () => {
    const { unmount } = mostrarComo(ADMIN)
    expect(within(await cartaoDe('Lia')).getByRole('button', { name: 'Cobrar' })).toBeInTheDocument()
    expect(within(await cartaoDe('Dona Marta')).getByRole('button', { name: 'Cobrar' })).toBeInTheDocument()
    unmount()

    mostrarComo(OPERADOR)
    await cartaoDe('Lia')
    expect(screen.queryByRole('button', { name: 'Cobrar' })).not.toBeInTheDocument()
  })

  it('não aparece na Conta só leitura, que não registra o recebimento que ele cobra', async () => {
    mostrarComo({ ...ADMIN, plano: 'COMPLETO', situacaoDoPlano: 'SOMENTE_LEITURA',
      vencimentoDoPlano: '2026-09-15', inicioDaSuspensao: '2026-09-19' })

    await cartaoDe('Lia')
    expect(screen.queryByRole('button', { name: 'Cobrar' })).not.toBeInTheDocument()
  })

  it('entrega ao compartilhamento a mensagem do cliente, com cada venda e o Pix do total, sem copiar', async () => {
    const share = compartilhamento(() => Promise.resolve())
    const escrever = areaDeTransferencia(() => Promise.resolve())
    mostrarComo(ADMIN)

    fireEvent.click(within(await cartaoDe('Lia')).getByRole('button', { name: 'Cobrar' }))
    await waitFor(() => expect(share).toHaveBeenCalledTimes(1))
    const texto = share.mock.calls[0][0].text ?? ''
    expect(texto.split('\n').slice(0, 5)).toEqual(['Cafeteria Aurora',
      `Olá, Lia. Seu saldo em aberto é de ${moeda.format(25)}:`,
      `12/11/2026: ${moeda.format(18)}`, `25/11/2026: ${moeda.format(7)}`,
      'Para pagar por Pix, copie o código abaixo e cole no aplicativo do seu banco:'])
    expect(texto.split('\n')[5]).toContain('540525.00')
    expect(escrever).not.toHaveBeenCalled()
    // A folha de compartilhamento aberta já é a resposta; uma frase a mais diria o que não se sabe.
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })

  it('o compartilhamento cancelado não mostra nada nem copia', async () => {
    const share = compartilhamento(() => Promise.reject(new DOMException('Cancelado', 'AbortError')))
    const escrever = areaDeTransferencia(() => Promise.resolve())
    mostrarComo(ADMIN)

    fireEvent.click(within(await cartaoDe('Lia')).getByRole('button', { name: 'Cobrar' }))
    await waitFor(() => expect(share).toHaveBeenCalledTimes(1))
    await waitFor(() => expect(screen.getAllByRole('button', { name: 'Cobrar' })[0]).toBeEnabled())
    expect(escrever).not.toHaveBeenCalled()
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('o compartilhamento que falha cai na cópia, e a frase só aparece depois da cópia feita', async () => {
    compartilhamento(() => Promise.reject(new DOMException('Recusado', 'NotAllowedError')))
    let terminarCopia = () => {}
    const escrever = areaDeTransferencia(() => new Promise<void>((resolver) => { terminarCopia = resolver }))
    mostrarComo(ADMIN)

    const lia = await cartaoDe('Lia')
    fireEvent.click(within(lia).getByRole('button', { name: 'Cobrar' }))
    await waitFor(() => expect(escrever).toHaveBeenCalledWith(expect.stringContaining('Olá, Lia.')))
    expect(screen.queryByText(/copiada/)).not.toBeInTheDocument()

    terminarCopia()
    expect(await within(lia).findByRole('status'))
      .toHaveTextContent('Mensagem para Lia copiada. Cole no WhatsApp ou em outro aplicativo.')
    expect(within(await cartaoDe('Dona Marta')).queryByRole('status')).not.toBeInTheDocument()
  })

  it('sem compartilhamento e com a cópia recusada, mostra o erro e o texto para copiar à mão', async () => {
    areaDeTransferencia(() => Promise.reject(new DOMException('Sem permissão', 'NotAllowedError')))
    mostrarComo(ADMIN)

    const marta = await cartaoDe('Dona Marta')
    fireEvent.click(within(marta).getByRole('button', { name: 'Cobrar' }))
    expect(await within(marta).findByRole('alert'))
      .toHaveTextContent('Não foi possível copiar. Selecione o texto abaixo e copie à mão.')
    const texto = within(marta).getByRole('textbox', { name: 'Mensagem de cobrança para Dona Marta' })
    expect(texto).toHaveAttribute('readonly')
    expect((texto as HTMLTextAreaElement).value).toMatch(/^Cafeteria Aurora\nOlá, Dona Marta\./)
    expect(screen.queryByText(/copiada/)).not.toBeInTheDocument()
  })

  it('sem área de transferência no aparelho, também mostra o texto para copiar à mão', async () => {
    mostrarComo(ADMIN)

    const lia = await cartaoDe('Lia')
    fireEvent.click(within(lia).getByRole('button', { name: 'Cobrar' }))
    expect(await within(lia).findByRole('textbox', { name: 'Mensagem de cobrança para Lia' })).toBeInTheDocument()
  })

  it('os botões ficam desligados enquanto o compartilhamento está aberto', async () => {
    let fechar = () => {}
    compartilhamento(() => new Promise<void>((resolver) => { fechar = resolver }))
    mostrarComo(ADMIN)

    fireEvent.click(within(await cartaoDe('Lia')).getByRole('button', { name: 'Cobrar' }))
    await waitFor(() => screen.getAllByRole('button', { name: 'Cobrar' })
      .forEach((botao) => expect(botao).toBeDisabled()))
    fechar()
    await waitFor(() => screen.getAllByRole('button', { name: 'Cobrar' })
      .forEach((botao) => expect(botao).toBeEnabled()))
  })

  it('o administrador sem chave Pix é avisado, e a mensagem sai sem o Pix', async () => {
    const share = compartilhamento(() => Promise.resolve())
    const { unmount } = mostrarComo({ ...ADMIN, chavePix: undefined, cidadePix: undefined })

    await cartaoDe('Lia')
    expect(screen.getByText(/para a cobrança levar o Pix do total\./))
      .toHaveTextContent('Cadastre a chave Pix em Configuração para a cobrança levar o Pix do total.')
    expect(screen.getByRole('link', { name: 'Configuração' })).toHaveAttribute('href', '/configuracao')
    fireEvent.click(within(await cartaoDe('Lia')).getByRole('button', { name: 'Cobrar' }))
    await waitFor(() => expect(share).toHaveBeenCalledTimes(1))
    expect(share.mock.calls[0][0].text).not.toContain('Pix')
    unmount()

    // Com a chave, não há o que avisar; o operador não cobra nem cadastra a chave.
    mostrarComo(ADMIN)
    await cartaoDe('Lia')
    expect(screen.queryByText(/para a cobrança levar o Pix/)).not.toBeInTheDocument()
    cleanup()
    mostrarComo({ ...OPERADOR, chavePix: undefined, cidadePix: undefined })
    await cartaoDe('Lia')
    expect(screen.queryByText(/para a cobrança levar o Pix/)).not.toBeInTheDocument()
  })
})
