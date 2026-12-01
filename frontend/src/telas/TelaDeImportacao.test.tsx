import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cadastro } from '../api/cadastro'
import { ChamadaInterrompida, ErroDaApi } from '../api/cliente'
import { importacao, type ItemLido, type UsoDaLeitura } from '../api/importacao'
import { SessaoContext } from '../sessao/contexto'
import { reduzirFoto } from './reduzirFoto'
import { TelaDeImportacao } from './TelaDeImportacao'

// O jsdom não desenha em canvas; a redução tem teste próprio, e aqui devolve uma foto pronta.
vi.mock('./reduzirFoto', async (original) => ({
  ...(await original<typeof import('./reduzirFoto')>()),
  reduzirFoto: vi.fn(),
}))

const usoDeHoje: UsoDaLeitura = { ligado: true, teto: 20, restantesHoje: 5, voltaEm: '2026-12-02' }

function item(nome: string, campos: Partial<ItemLido> = {}): ItemLido {
  return { nome, preco: 5, unidade: null, categoria: null, tipo: 'PRODUTO', pendencias: [], avisos: [], ...campos }
}

const leituraDoCafe: ItemLido[] = [
  item('Café coado', { preco: 5.5, categoria: 'Cafés', tipo: 'SERVICO' }),
  item('Água da casa', { preco: 0, avisos: ['Preço zero. Confira se o item é cortesia ou se faltou o preço.'] }),
  item('Coxinha', { preco: 7.5 }),
  item('Bolo de cenoura', { preco: null, pendencias: ['Sem preço legível. Informe o preço.'] }),
]

beforeEach(() => {
  vi.spyOn(importacao, 'uso').mockResolvedValue(usoDeHoje)
  vi.spyOn(cadastro, 'produtos').mockResolvedValue([{
    id: 'p-1', tipo: 'PRODUTO', nome: 'coxinha', preco: 7, codigo: null, categoria: null, unidade: null, atributos: {},
  }])
})
afterEach(() => vi.restoreAllMocks())

function mostrar() {
  render(<SessaoContext.Provider value={{
    identidade: {
      usuarioId: 'u-1', nome: 'Ana', perfil: 'ADMIN', contaId: 'c-1', nomeNegocio: 'Cafeteria Aurora',
      estoqueHabilitado: false,
    },
    entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
  }}><MemoryRouter><TelaDeImportacao /></MemoryRouter></SessaoContext.Provider>)
}

async function lerTexto(texto = 'Café coado 5,50') {
  fireEvent.change(screen.getByLabelText('Lista ou mensagem com os preços'), { target: { value: texto } })
  fireEvent.click(screen.getByRole('button', { name: 'Ler o texto' }))
  await screen.findByRole('heading', { name: 'Revisão' })
}

describe('cadastro por foto ou texto', () => {
  it('sem rede, a leitura fica desligada e diz que volta com a internet', async () => {
    vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
    mostrar()

    fireEvent.change(screen.getByLabelText('Lista ou mensagem com os preços'), { target: { value: 'Café 5,00' } })

    expect(screen.getByRole('button', { name: 'Ler o texto' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Ler a foto' })).toBeDisabled()
    expect(screen.getByText('A leitura volta com a internet.')).toBeInTheDocument()
    expect(importacao.uso).not.toHaveBeenCalled()
  })

  it('mostra quantas leituras restam hoje', async () => {
    mostrar()
    expect(await screen.findByText('5 leituras restantes hoje.')).toBeInTheDocument()
  })

  it('desligado no servidor, a tela não oferece a leitura', async () => {
    vi.mocked(importacao.uso).mockResolvedValue({ ...usoDeHoje, ligado: false })
    mostrar()

    expect(await screen.findByText(/não está disponível neste servidor/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Ler o texto' })).not.toBeInTheDocument()
  })

  it('na revisão, o item claro vem marcado; o duvidoso, desmarcado com o motivo; o pendente, sem poder marcar', async () => {
    vi.spyOn(importacao, 'lerTexto').mockResolvedValue({ itens: leituraDoCafe, limiteAtingido: false })
    mostrar()
    await lerTexto()

    expect(importacao.lerTexto).toHaveBeenCalledWith('Café coado 5,50', expect.any(AbortSignal))
    expect(screen.getByRole('checkbox', { name: 'Cadastrar Café coado' })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'Cadastrar Água da casa' })).not.toBeChecked()
    expect(screen.getByText('Preço zero. Confira se o item é cortesia ou se faltou o preço.')).toBeInTheDocument()
    const coxinha = screen.getByRole('checkbox', { name: 'Cadastrar Coxinha' })
    expect(coxinha).not.toBeChecked()
    expect(within(coxinha.closest('li') as HTMLElement).getByText('Já existe um item ativo com este nome.')).toBeInTheDocument()
    const bolo = screen.getByRole('checkbox', { name: 'Cadastrar Bolo de cenoura' })
    expect(bolo).toBeDisabled()
    expect(screen.getByText('Sem preço legível. Informe o preço.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Cadastrar 1 item' })).toBeEnabled()
  })

  it('cadastra só o marcado, pelo caminho do cadastro, e tira da revisão o que entrou', async () => {
    vi.spyOn(importacao, 'lerTexto').mockResolvedValue({ itens: leituraDoCafe, limiteAtingido: false })
    const criar = vi.spyOn(cadastro, 'criarProduto').mockResolvedValue({ id: 'novo' })
    mostrar()
    await lerTexto()

    fireEvent.click(screen.getByRole('button', { name: 'Cadastrar 1 item' }))

    expect(await screen.findByText('1 item cadastrado.')).toBeInTheDocument()
    expect(criar).toHaveBeenCalledTimes(1)
    expect(criar).toHaveBeenCalledWith({
      tipo: 'SERVICO', nome: 'Café coado', preco: 5.5, codigo: null, categoria: 'Cafés', unidade: null, atributos: {},
    })
    expect(screen.queryByRole('checkbox', { name: 'Cadastrar Café coado' })).not.toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Cadastrar Coxinha' })).toBeInTheDocument()
  })

  it('o item sem preço se marca depois de corrigido, e o duvidoso com um toque', async () => {
    vi.spyOn(importacao, 'lerTexto').mockResolvedValue({ itens: leituraDoCafe, limiteAtingido: false })
    mostrar()
    await lerTexto()
    const bolo = screen.getByRole('checkbox', { name: 'Cadastrar Bolo de cenoura' })
    const precoDoBolo = within(bolo.closest('li') as HTMLElement).getByLabelText('Preço (R$)')

    fireEvent.change(precoDoBolo, { target: { value: '8,00' } })
    expect(bolo).toBeEnabled()
    expect(bolo).not.toBeChecked()
    expect(screen.queryByText('Sem preço legível. Informe o preço.')).not.toBeInTheDocument()
    fireEvent.click(bolo)
    fireEvent.click(screen.getByRole('checkbox', { name: 'Cadastrar Água da casa' }))
    fireEvent.click(screen.getByRole('checkbox', { name: 'Cadastrar Café coado' }))

    expect(bolo).toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'Cadastrar Café coado' })).not.toBeChecked()
    expect(screen.getByRole('button', { name: 'Cadastrar 2 itens' })).toBeEnabled()
  })

  it('sem servidor na hora de cadastrar, diz que o item ficou guardado no aparelho', async () => {
    vi.spyOn(importacao, 'lerTexto').mockResolvedValue({ itens: [item('Pão francês', { preco: 1 })], limiteAtingido: false })
    vi.spyOn(cadastro, 'criarProduto').mockImplementation(async () => {
      vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
      return { id: 'guardado' }
    })
    mostrar()
    await lerTexto()

    fireEvent.click(screen.getByRole('button', { name: 'Cadastrar 1 item' }))

    expect(await screen.findByText('1 item guardado neste aparelho, aguardando sincronização.')).toBeInTheDocument()
    expect(screen.queryByText(/cadastrado/)).not.toBeInTheDocument()
  })

  it('a foto escolhida é reduzida antes de ir, e com cem itens a tela avisa que pode haver mais', async () => {
    const reduzida = new Blob([new Uint8Array([0xff, 0xd8, 0xff])], { type: 'image/jpeg' })
    vi.mocked(reduzirFoto).mockResolvedValue(reduzida)
    const cem = Array.from({ length: 100 }, (_, posicao) => item(`Item ${posicao + 1}`))
    const lerFoto = vi.spyOn(importacao, 'lerFoto').mockResolvedValue({ itens: cem, limiteAtingido: true })
    mostrar()
    const foto = new File([new Uint8Array([1, 2, 3])], 'cardapio.jpg', { type: 'image/jpeg' })

    fireEvent.change(screen.getByLabelText('Foto do cardápio ou do quadro de preços'), { target: { files: [foto] } })
    fireEvent.click(screen.getByRole('button', { name: 'Ler a foto' }))

    expect(await screen.findByText(/chegou a 100 itens, o máximo por envio/)).toBeInTheDocument()
    expect(reduzirFoto).toHaveBeenCalledWith(foto)
    expect(lerFoto).toHaveBeenCalledWith(reduzida, expect.any(AbortSignal))
    expect(screen.getByRole('button', { name: 'Cadastrar 100 itens' })).toBeEnabled()
  })

  it('a recusa do servidor aparece como veio, e a tela continua pronta para outra leitura', async () => {
    vi.spyOn(importacao, 'lerTexto').mockRejectedValue(new ErroDaApi(429, 'Too Many Requests',
      'A Conta já fez os 20 envios de hoje. A leitura por foto ou texto volta amanhã, 02/12/2026.', {}))
    mostrar()
    fireEvent.change(screen.getByLabelText('Lista ou mensagem com os preços'), { target: { value: 'Café 5,00' } })
    fireEvent.click(screen.getByRole('button', { name: 'Ler o texto' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'A Conta já fez os 20 envios de hoje. A leitura por foto ou texto volta amanhã, 02/12/2026.')
    expect(screen.getByLabelText('Lista ou mensagem com os preços')).toHaveValue('Café 5,00')
  })

  it('Desistir interrompe a espera e diz que o envio pode ter contado', async () => {
    vi.spyOn(importacao, 'lerTexto').mockImplementation((_texto, sinal) => new Promise((_, recusar) => {
      sinal?.addEventListener('abort', () => recusar(new ChamadaInterrompida()))
    }))
    mostrar()
    fireEvent.change(screen.getByLabelText('Lista ou mensagem com os preços'), { target: { value: 'Café 5,00' } })
    fireEvent.click(screen.getByRole('button', { name: 'Ler o texto' }))

    expect(await screen.findByText('Lendo o texto. Pode levar até dois minutos.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Desistir' }))

    expect(await screen.findByText(/Leitura interrompida/)).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Desistir' })).not.toBeInTheDocument())
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})
