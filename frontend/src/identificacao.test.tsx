import 'fake-indexeddb/auto'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from './App'
import { empresaQueOferece, enderecoDoWhatsApp, IDENTIFICACAO, numeroDoWhatsApp } from './identificacao'
import { comEmpresaDeTeste } from './identificacaoDeTeste'
import { gravarIdentidade, gravarToken } from './sessao/armazenamento'
import { SessaoProvider } from './sessao/SessaoProvider'
import { tokenComExpiracao } from './sessao/tokenDeTeste'

// O registro do service worker só existe no build do Vite; aqui não há versão nova a oferecer.
vi.mock('virtual:pwa-register/react', () => ({
  useRegisterSW: () => ({
    needRefresh: [false, () => undefined],
    offlineReady: [false, () => undefined],
    updateServiceWorker: () => Promise.resolve(),
  }),
}))

comEmpresaDeTeste()

beforeEach(() => {
  vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => undefined)))
})

afterEach(() => vi.restoreAllMocks())

function abrir(caminho: string) {
  render(<MemoryRouter initialEntries={[caminho]}><SessaoProvider><App /></SessaoProvider></MemoryRouter>)
}

const LINHA = 'Empresa de Exemplo Ltda · CNPJ 12.345.678/0001-95 · Rua das Flores, 100, Centro · '
  + 'WhatsApp (11) 90000-0000 · atendimento@exemplo.com.br'

describe('identificação da empresa', () => {
  it('fica no pé da entrada, para quem ainda não entrou', () => {
    abrir('/entrar')

    expect(screen.getByText(/^Empresa de Exemplo Ltda/)).toHaveTextContent(LINHA)
  })

  it.each(['ADMIN', 'OPERADOR'] as const)('fica no rodapé do aplicativo, com o perfil %s', (perfil) => {
    gravarToken(tokenComExpiracao(new Date(Date.now() + 60 * 60 * 1000)))
    gravarIdentidade({
      usuarioId: 'ana', nome: 'Ana', perfil, contaId: 'conta', nomeNegocio: 'Cafeteria Aurora',
      estoqueHabilitado: false,
    })
    abrir('/')

    expect(screen.getByRole('contentinfo')).toHaveTextContent(LINHA)
  })

  it('em branco, diz que falta preencher em vez de mostrar a frase pela metade', () => {
    Object.assign(IDENTIFICACAO, { cnpj: '', whatsapp: '' })
    abrir('/entrar')

    expect(screen.getByText(/^Identificação da empresa a preencher/))
      .toHaveTextContent('WhatsApp (número a preencher)')
    expect(empresaQueOferece()).toBe('(identificação da empresa a preencher)')
  })

  it('o número de oito algarismos também é lido, e o texto da conversa vai escapado', () => {
    IDENTIFICACAO.whatsapp = '551130000000'

    expect(numeroDoWhatsApp()).toBe('(11) 3000-0000')
    expect(enderecoDoWhatsApp('Valor: R$ 99,90\nPlano')).toBe('https://wa.me/551130000000?text=Valor%3A%20R%24%2099%2C90%0APlano')
  })
})
