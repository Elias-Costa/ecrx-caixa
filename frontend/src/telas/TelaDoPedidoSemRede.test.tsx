import 'fake-indexeddb/auto'
import { deleteDB } from 'idb'
import { act, fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cadastro, type Produto } from '../api/cadastro'
import { caixa } from '../api/caixa'
import { registrarResposta } from '../api/conexao'
import { pedidos, type RascunhoDoPedido } from '../api/pedidos'
import { criarCaixaLocal } from '../offline/caixaLocal'
import { listarGestos } from '../offline/fila'
import { gravarIdentidade, gravarToken } from '../sessao/armazenamento'
import { SessaoContext } from '../sessao/contexto'
import type { Identidade } from '../sessao/Identidade'
import { tokenComExpiracao } from '../sessao/tokenDeTeste'
import type { AvisoDoPedido } from './TelaDoPedido'
import { TelaDoPedido } from './TelaDoPedido'

const identidade: Identidade = {
  contaId: 'conta-a', usuarioId: 'ana', nome: 'Ana', nomeNegocio: 'Lanchonete Aurora',
  perfil: 'OPERADOR', estoqueHabilitado: false,
}
const aberta = {
  id: '00000000-0000-4000-8000-0000000000aa', usuarioId: 'ana', valorAbertura: 0, valorFechamentoEsperado: 0,
  valorFechamentoContado: null, diferenca: null, abertaEm: new Date().toISOString(),
  fechadaEm: null, status: 'ABERTA' as const,
}

function produto(id: string, nome: string, preco: number, unidade: string | null): Produto {
  return { id, versao: 1, tipo: 'PRODUTO', nome, preco, codigo: null, categoria: null, unidade, atributos: {} }
}

const xbacon = produto('00000000-0000-4000-8000-000000000001', 'X-Bacon', 25, 'un')
const queijo = produto('00000000-0000-4000-8000-000000000002', 'Queijo minas', 59.9, 'kg')
const PEDIDO = 'Oi, aqui é a Joana, (11) 99999-8888\nquero 2 xbacon e 300g de queijo e 1 pastel de palmito'
const RASCUNHO: RascunhoDoPedido = {
  itens: [
    { posicao: 2, quantidade: 2, trecho: '2 xbacon', pendencias: [] },
    { posicao: 1, quantidade: 0.3, trecho: '300g de queijo', pendencias: [] },
  ],
  naoAchados: [{ trecho: '1 pastel de palmito' }],
  limiteAtingido: false,
}
// Cada gesto abre o IndexedDB simulado mais de uma vez; com a suíte inteira em paralelo, a espera
// padrão não basta.
const espera = { timeout: 10000 }

let comRede = true

function VenderDeTeste() {
  const aviso = (useLocation().state as { avisoDoPedido?: AvisoDoPedido } | null)?.avisoDoPedido
  return <p>No Vender. {aviso ? `${aviso.tipo}: ${aviso.texto}` : 'Sem aviso.'}</p>
}

function mostrar() {
  render(<MemoryRouter initialEntries={['/vender/pedido']}><SessaoContext.Provider value={{
    identidade, entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><Routes>
    <Route path="/vender/pedido" element={<TelaDoPedido />} />
    <Route path="/vender" element={<VenderDeTeste />} />
  </Routes></SessaoContext.Provider></MemoryRouter>)
}

function semRede() {
  comRede = false
  act(() => { window.dispatchEvent(new Event('offline')) })
}

beforeEach(async () => {
  await deleteDB('ecrx-caixa-offline')
  gravarToken(tokenComExpiracao(new Date(Date.now() + 60 * 60 * 1000)))
  gravarIdentidade(identidade)
  comRede = true
  vi.spyOn(navigator, 'onLine', 'get').mockImplementation(() => comRede)
  // O que a tela pedisse fora dos falsos ficaria sem resposta, em vez de marcar o aparelho sem servidor.
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => undefined)))
  registrarResposta()
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue(aberta)
  vi.spyOn(caixa, 'consultar').mockResolvedValue(aberta)
  vi.spyOn(cadastro, 'produtos').mockResolvedValue([xbacon, queijo])
  vi.spyOn(pedidos, 'uso').mockResolvedValue({ ligado: true, teto: 50, restantesHoje: 50, voltaEm: '2026-12-03' })
  vi.spyOn(pedidos, 'lerTexto').mockResolvedValue(RASCUNHO)
})
afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('pedido colado sem rede', () => {
  it('a comanda criada sem rede depois da leitura vai para a fila do aparelho pelos gestos da venda, sem o texto do pedido', async () => {
    mostrar()
    fireEvent.change(await screen.findByLabelText('Texto do pedido'), { target: { value: PEDIDO } })
    fireEvent.click(screen.getByRole('button', { name: 'Ler o pedido' }))
    await screen.findByRole('heading', { name: 'Conferência' })

    semRede()
    fireEvent.click(screen.getByRole('button', { name: 'Criar comanda com 2 itens' }))

    expect(await screen.findByText('No Vender. info: Comanda do pedido guardada neste aparelho com 2 itens, aguardando'
      + ' sincronização. Ela está em Vendas deste caixa, para retomar.', {}, espera)).toBeInTheDocument()
    const gestos = await listarGestos()
    const inicio = gestos.filter((gesto) => gesto.tipo === 'venda.iniciar')
    const itens = gestos.filter((gesto) => gesto.tipo === 'venda.adicionarItem')
    expect(inicio).toHaveLength(1)
    expect(inicio[0].payload).toMatchObject({ sessaoCaixaId: aberta.id })
    expect(itens.map((gesto) => gesto.registroId)).toEqual([inicio[0].registroId, inicio[0].registroId])
    expect(itens.map((gesto) => gesto.payload)).toEqual([
      expect.objectContaining({ produtoId: xbacon.id, quantidade: 2, precoUnitario: 25, desconto: 0 }),
      expect.objectContaining({ produtoId: queijo.id, quantidade: 0.3, precoUnitario: 59.9, desconto: 0 }),
    ])
    const naFila = JSON.stringify(gestos)
    for (const doPedido of ['Joana', '99999', 'xbacon', 'palmito']) expect(naFila).not.toContain(doPedido)
    expect(pedidos.lerTexto).toHaveBeenCalledOnce()
  })

  it('o item com aviso, marcado depois da leitura, entra na comanda criada sem rede', async () => {
    vi.mocked(pedidos.lerTexto).mockResolvedValue({ ...RASCUNHO, itens: [
      { ...RASCUNHO.itens[0], avisos: ['O trecho não se parece com o nome do item.'] },
      { ...RASCUNHO.itens[1], avisos: [] },
    ] })
    mostrar()
    fireEvent.change(await screen.findByLabelText('Texto do pedido'), { target: { value: PEDIDO } })
    fireEvent.click(screen.getByRole('button', { name: 'Ler o pedido' }))
    await screen.findByRole('heading', { name: 'Conferência' })

    semRede()
    const incluir = screen.getByRole('checkbox', { name: 'Incluir X-Bacon' })
    expect(incluir).not.toBeChecked()
    fireEvent.click(incluir)
    fireEvent.click(screen.getByRole('button', { name: 'Criar comanda com 2 itens' }))

    expect(await screen.findByText('No Vender. info: Comanda do pedido guardada neste aparelho com 2 itens, aguardando'
      + ' sincronização. Ela está em Vendas deste caixa, para retomar.', {}, espera)).toBeInTheDocument()
    const itens = (await listarGestos()).filter((gesto) => gesto.tipo === 'venda.adicionarItem')
    expect(itens.map((gesto) => gesto.payload)).toEqual([
      expect.objectContaining({ produtoId: xbacon.id, quantidade: 2, precoUnitario: 25 }),
      expect.objectContaining({ produtoId: queijo.id, quantidade: 0.3, precoUnitario: 59.9 }),
    ])
    expect(JSON.stringify(await listarGestos())).not.toContain('trecho')
  })

  it('sem rede, o botão fica desligado e diz que a leitura volta com a internet', async () => {
    comRede = false
    await criarCaixaLocal().abrir(20)
    mostrar()
    fireEvent.change(await screen.findByLabelText('Texto do pedido', {}, espera), { target: { value: PEDIDO } })

    expect(screen.getByText('A leitura volta com a internet.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ler o pedido' })).toBeDisabled()
    expect(pedidos.uso).not.toHaveBeenCalled()
    expect(pedidos.lerTexto).not.toHaveBeenCalled()
  })
})
