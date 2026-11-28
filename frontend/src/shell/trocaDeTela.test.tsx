import 'fake-indexeddb/auto'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from '../App'
import { cadastro } from '../api/cadastro'
import { caixa } from '../api/caixa'
import { vendas } from '../api/vendas'
import { gravarIdentidade, gravarToken } from '../sessao/armazenamento'
import { SessaoContext } from '../sessao/contexto'
import type { Identidade } from '../sessao/Identidade'
import { SessaoProvider } from '../sessao/SessaoProvider'
import { tokenComExpiracao } from '../sessao/tokenDeTeste'

// O registro do service worker só existe no build do Vite; aqui não há versão nova a oferecer.
vi.mock('virtual:pwa-register/react', () => ({
  useRegisterSW: () => ({
    needRefresh: [false, () => undefined],
    offlineReady: [false, () => undefined],
    updateServiceWorker: () => Promise.resolve(),
  }),
}))

const ana: Identidade = {
  usuarioId: 'usuario-1', nome: 'Ana', perfil: 'OPERADOR', contaId: 'conta-1',
  nomeNegocio: 'Loja da Esquina', estoqueHabilitado: false,
}
const bia: Identidade = {
  ...ana, usuarioId: 'usuario-2', nome: 'Bia', perfil: 'ADMIN', estoqueHabilitado: true,
  recursos: ['RELATORIOS', 'ESTOQUE', 'MULTIUSUARIO'],
}
const caixaAberto = {
  id: 'sessao-1', usuarioId: ana.usuarioId, valorAbertura: 0, valorFechamentoEsperado: 0,
  valorFechamentoContado: null, diferenca: null, abertaEm: '2026-11-28T12:00:00Z',
  fechadaEm: null, status: 'ABERTA' as const,
}

/**
 * A marca do navegador de que a pessoa já tocou ou digitou na página, que o jsdom não tem. A página
 * começa sem ela, como no navegador, e o toque do teste a liga.
 */
function marcarInteracao(houve: boolean) {
  Object.defineProperty(navigator, 'userActivation', {
    configurable: true, value: { hasBeenActive: houve, isActive: houve },
  })
}

beforeEach(() => {
  document.title = ''
  marcarInteracao(false)
  // O que as telas e o envio da fila pedissem fora dos falsos ficaria sem resposta.
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => undefined)))
  vi.spyOn(caixa, 'abertaDoOperadorAtual').mockResolvedValue(caixaAberto)
  vi.spyOn(vendas, 'daSessao').mockResolvedValue([])
  vi.spyOn(vendas, 'conciliacoesPix').mockResolvedValue([])
  vi.spyOn(cadastro, 'clientes').mockResolvedValue([])
})

afterEach(() => {
  vi.restoreAllMocks()
  Reflect.deleteProperty(navigator, 'userActivation')
})

/** Com a sessão guardada neste aparelho, como depois de entrar; sem identidade, ninguém entrou. */
function abrir(caminho: string, identidade: Identidade | null = ana) {
  if (identidade) {
    gravarToken(tokenComExpiracao(new Date(Date.now() + 60 * 60 * 1000)))
    gravarIdentidade(identidade)
  }
  render(
    <MemoryRouter initialEntries={[caminho]}>
      <SessaoProvider>
        <App />
      </SessaoProvider>
    </MemoryRouter>,
  )
}

/** O clique do navegador marca a interação e põe o foco no link antes de seguir; o do jsdom, não. */
function tocar(link: HTMLElement) {
  marcarInteracao(true)
  link.focus()
  fireEvent.click(link)
}

describe('o título da aba', () => {
  it.each([
    ['/entrar', 'Entrar · ECRX Caixa'],
    ['/privacidade', 'Aviso de privacidade · ECRX Caixa'],
    ['/termos', 'Termos de uso · ECRX Caixa'],
    ['/aparelho', 'Apagar os dados deste aparelho · ECRX Caixa'],
  ])('a página pública %s se chama %s', (caminho, titulo) => {
    abrir(caminho, null)

    expect(document.title).toBe(titulo)
  })

  it.each([
    ['/vender', 'Vender · ECRX Caixa'],
    ['/caixa', 'Caixa · ECRX Caixa'],
    ['/produtos', 'Produtos · ECRX Caixa'],
    ['/clientes', 'Clientes · ECRX Caixa'],
    ['/fiado', 'Fiado · ECRX Caixa'],
    ['/sincronizacao', 'Sincronização · ECRX Caixa'],
    ['/senha', 'Minha conta · ECRX Caixa'],
    ['/primeiros-passos', 'Primeiros passos · ECRX Caixa'],
    ['/estoque', 'Estoque · ECRX Caixa'],
    ['/relatorios', 'Relatórios · ECRX Caixa'],
    ['/usuarios', 'Usuários · ECRX Caixa'],
    ['/configuracao', 'Configuração · ECRX Caixa'],
    ['/plano', 'Plano · ECRX Caixa'],
  ])('a tela %s se chama pelo rótulo do menu: %s', (caminho, titulo) => {
    abrir(caminho, bia)

    expect(document.title).toBe(titulo)
  })

  it('a senha provisória dá o título dela à rota que toma', () => {
    abrir('/vender', { ...ana, senhaProvisoria: true })
    expect(screen.getByRole('heading', { level: 1, name: 'Escolha a sua senha' })).toBeInTheDocument()
    expect(document.title).toBe('Escolha a sua senha · ECRX Caixa')
  })

  it('os termos por aceitar dão o título deles à rota que tomam', () => {
    abrir('/caixa', { ...bia, termosPendentes: true })
    expect(screen.getByRole('heading', { level: 1, name: 'Termos de uso' })).toBeInTheDocument()
    expect(document.title).toBe('Termos de uso · ECRX Caixa')
  })

  it('muda com a tela, pelo menu', async () => {
    abrir('/caixa')
    expect(document.title).toBe('Caixa · ECRX Caixa')

    tocar(screen.getByRole('link', { name: 'Clientes' }))

    await waitFor(() => expect(document.title).toBe('Clientes · ECRX Caixa'))
  })
})

describe('o foco na troca de tela', () => {
  it('a tela que abre sozinha fica com o navegador: nada recebe o foco, e o primeiro Tab segue no atalho', () => {
    abrir('/caixa')

    expect(screen.getByRole('heading', { level: 2, name: 'Caixa' })).not.toHaveFocus()
    expect(document.body).toHaveFocus()
  })

  it('o navegador sem a marca de interação leva o foco ao título como se a pessoa tivesse agido', () => {
    Reflect.deleteProperty(navigator, 'userActivation')
    abrir('/caixa')

    expect(screen.getByRole('heading', { level: 2, name: 'Caixa' })).toHaveFocus()
  })

  it('da senha provisória aos termos, sem mudar o endereço, o foco vai ao título dos termos', async () => {
    const sessao = (identidade: Identidade) => <MemoryRouter initialEntries={['/']}>
      <SessaoContext.Provider value={{
        identidade, entrar: vi.fn(), sair: vi.fn(), atualizarIdentidade: vi.fn(), relerIdentidade: vi.fn(),
      }}><App /></SessaoContext.Provider>
    </MemoryRouter>
    const { rerender } = render(sessao({ ...bia, senhaProvisoria: true, termosPendentes: true }))
    expect(screen.getByRole('heading', { level: 1, name: 'Escolha a sua senha' })).not.toHaveFocus()

    // O toque em Trocar a senha, que fica desligado enquanto a troca corre e perde o foco.
    tocar(screen.getByRole('button', { name: 'Trocar a senha' }))
    rerender(sessao({ ...bia, termosPendentes: true }))

    const termos = screen.getByRole('heading', { level: 1, name: 'Termos de uso' })
    await waitFor(() => expect(termos).toHaveFocus())
    expect(document.title).toBe('Termos de uso · ECRX Caixa')
  })

  it('pelo menu, o foco sai do item tocado e vai ao título da tela nova', async () => {
    abrir('/caixa')

    tocar(screen.getByRole('link', { name: 'Clientes' }))

    expect(await screen.findByRole('heading', { level: 2, name: 'Clientes' })).toHaveFocus()
  })

  it('fora do shell, vai ao título da página, que não declara o foco', async () => {
    abrir('/entrar', null)

    tocar(screen.getByRole('link', { name: 'Aviso de privacidade' }))

    const titulo = await screen.findByRole('heading', { level: 1, name: 'Aviso de privacidade' })
    await waitFor(() => expect(titulo).toHaveFocus())
    // Fica fora do Tab: o foco chega a ele só pela troca de tela.
    expect(titulo).toHaveAttribute('tabindex', '-1')
  })

  it('a venda fica com a busca, onde o leitor de código digita', async () => {
    abrir('/caixa')

    tocar(screen.getByRole('link', { name: 'Vender' }))

    const busca = await screen.findByLabelText('Produto por nome ou código')
    await waitFor(() => expect(busca).toHaveFocus())
  })

  it('a entrada com mouse fica com o e-mail, que ela mesma focou', async () => {
    vi.stubGlobal('matchMedia', (consulta: string) => ({ matches: consulta === '(pointer: fine)',
      addEventListener: vi.fn(), removeEventListener: vi.fn() }))
    abrir('/privacidade', null)

    tocar(screen.getByRole('link', { name: 'Voltar para o acesso' }))

    const email = await screen.findByLabelText('E-mail')
    expect(email).toHaveFocus()
  })
})

describe('o atalho para o conteúdo', () => {
  it('é o primeiro do Tab no shell e leva o foco ao conteúdo, sem mudar o endereço', () => {
    abrir('/caixa')
    const atalho = screen.getByRole('link', { name: 'Pular para o conteúdo' })
    const focaveis = document.querySelectorAll('a[href], button:not([disabled]), input, select, textarea')
    expect(focaveis[0]).toBe(atalho)

    // O clique devolve false quando o tratador impede o padrão, que levaria o # ao endereço.
    expect(fireEvent.click(atalho)).toBe(false)

    expect(screen.getByRole('main')).toHaveFocus()
    expect(screen.getByRole('main')).toHaveAttribute('id', 'conteudo')
  })

  it('não tira o foco da busca da venda', async () => {
    abrir('/vender')

    const busca = await screen.findByLabelText('Produto por nome ou código')
    expect(busca).toHaveFocus()
  })
})

describe('as licenças de terceiros', () => {
  it.each([
    ['no rodapé do shell', '/caixa', ana],
    ['no pé da entrada', '/entrar', null],
  ])('ficam %s, numa aba nova, porque o aplicativo instalado não tem botão de voltar', (_onde, caminho, identidade) => {
    abrir(caminho, identidade)

    const link = screen.getByRole('link', { name: 'Licenças de terceiros' })
    expect(link).toHaveAttribute('href', '/licencas.txt')
    expect(link).toHaveAttribute('target', '_blank')
  })
})
