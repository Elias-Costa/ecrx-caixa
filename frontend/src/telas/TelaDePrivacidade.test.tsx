import 'fake-indexeddb/auto'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from '../App'
import { comEmpresaDeTeste } from '../identificacaoDeTeste'
import { gravarIdentidade, gravarToken } from '../sessao/armazenamento'
import type { Identidade } from '../sessao/Identidade'
import { SessaoProvider } from '../sessao/SessaoProvider'
import { tokenComExpiracao } from '../sessao/tokenDeTeste'
import { VERSAO_DO_AVISO } from './versaoDosTermos'

// O registro do service worker só existe no build do Vite; aqui não há versão nova a oferecer.
vi.mock('virtual:pwa-register/react', () => ({
  useRegisterSW: () => ({
    needRefresh: [false, () => undefined],
    offlineReady: [false, () => undefined],
    updateServiceWorker: () => Promise.resolve(),
  }),
}))

const ana: Identidade = {
  usuarioId: 'ana', nome: 'Ana', perfil: 'OPERADOR', contaId: 'conta',
  nomeNegocio: 'Cafeteria Aurora', estoqueHabilitado: false,
}

const bia: Identidade = { ...ana, usuarioId: 'bia', nome: 'Bia', perfil: 'ADMIN' }

/** As oito seções, uma por inciso do art. 9º da LGPD, mais o legítimo interesse e a versão. */
const SECOES = [
  'Quem trata os dados',
  'Contato',
  'Dados, para que servem e com que base',
  'Registros de segurança',
  'Onde ficam e por quanto tempo',
  'Com quem é compartilhado',
  'Seus direitos',
  'Versões e termos',
]

comEmpresaDeTeste()

beforeEach(() => {
  // Sem rede e sem resposta do servidor: a identidade só muda pelo que o teste grava, e a fila do
  // aparelho não tenta enviar nada.
  vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
  vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => undefined)))
})

afterEach(() => vi.restoreAllMocks())

function entrarComo(identidade: Identidade) {
  gravarToken(tokenComExpiracao(new Date(Date.now() + 60 * 60 * 1000)))
  gravarIdentidade(identidade)
}

function abrir(caminho: string) {
  render(
    <MemoryRouter initialEntries={[caminho]}>
      <SessaoProvider>
        <App />
      </SessaoProvider>
    </MemoryRouter>,
  )
}

describe('TelaDePrivacidade', () => {
  it('é pública, com a data da versão, uma seção por inciso e o link para os termos', () => {
    abrir('/privacidade')

    expect(screen.getByRole('heading', { level: 1, name: 'Aviso de privacidade' })).toBeInTheDocument()
    const [ano, mes, dia] = VERSAO_DO_AVISO.split('-')
    expect(screen.getByText(new RegExp(`Versão de ${dia}/${mes}/${ano}`))).toBeInTheDocument()
    expect(screen.getAllByRole('heading', { level: 2 }).map((titulo) => titulo.textContent))
      .toEqual(SECOES)
    expect(screen.getByRole('link', { name: 'termos de uso' })).toHaveAttribute('href', '/termos')
    expect(screen.getByRole('link', { name: 'Voltar para o acesso' })).toHaveAttribute('href', '/entrar')
  })

  it('diz no item do aparelho quando a câmera abre, onde o código é lido e que nenhuma imagem sai', () => {
    abrir('/privacidade')

    const aparelho = screen.getByText('No aparelho:').closest('li')
    expect(aparelho).toHaveTextContent('só abre quando a pessoa toca no ícone de código de barras')
    expect(aparelho).toHaveTextContent('o código é lido no próprio aparelho')
    expect(aparelho).toHaveTextContent('fecha ao ler, ao falhar e quando a janela dela fecha')
    expect(aparelho).toHaveTextContent('nenhuma imagem é guardada nem enviada')
  })

  it('diz que o administrador que não quer os resumos por e-mail os desliga em Minha conta', () => {
    abrir('/privacidade')

    const administrador = screen.getByText('Administrador e Conta:').closest('li')
    expect(administrador).toHaveTextContent('o resumo de cada caixa fechado e, na segunda-feira, o da semana que terminou')
    expect(administrador).toHaveTextContent('quem não quiser recebê-los desliga em Minha conta')
    expect(administrador).toHaveTextContent('O envio do resumo da semana a cada administrador fica registrado')
  })

  it('diz que o que a Conta compartilha pelo aparelho sai pelo aplicativo que ela escolher', () => {
    abrir('/privacidade')

    expect(screen.getByText(/o que a Conta compartilha pelo aparelho, como um comprovante, sai pelo aplicativo que ela escolher/))
      .toBeInTheDocument()
  })

  it('diz que empresa trata os dados, com o CNPJ e o endereço', () => {
    abrir('/privacidade')

    expect(screen.getByText(/oferecido por Empresa de Exemplo Ltda, CNPJ 12\.345\.678\/0001-95, com sede em Rua das Flores, 100, Centro\./))
      .toBeInTheDocument()
  })

  it('o pedido sobre dados pessoais e o encerramento vão só ao e-mail no Brasil; o WhatsApp fica com as dúvidas e o plano', () => {
    abrir('/privacidade')

    const email = screen.getByRole('link', { name: 'atendimento@exemplo.com.br' }).closest('p')
    expect(email).toHaveTextContent('Os pedidos sobre dados pessoais, o pedido de encerramento da Conta')
    expect(email).toHaveTextContent('guarda as mensagens no Brasil')
    const whatsapp = screen.getByRole('link', { name: 'WhatsApp (11) 90000-0000' }).closest('p')
    expect(whatsapp).toHaveTextContent('As dúvidas de uso, o pedido de plano e o administrador que esqueceu a senha')
    expect(whatsapp).toHaveTextContent('A desistência nos sete dias depois do primeiro pagamento vale por ele ou pelo e-mail')
    expect(whatsapp).toHaveTextContent('não mande por ele dado de Cliente nem de funcionário')
    expect(screen.getByText(/Fora as mensagens pelo WhatsApp, nenhum dado pessoal sai do Brasil/)).toBeInTheDocument()
  })

  it.each(['/privacidade', '/termos'])('nenhum texto de %s cita o Gmail nem diz que quem oferece é pessoa natural', (caminho) => {
    abrir(caminho)

    expect(document.body).not.toHaveTextContent(/gmail|google|pessoa natural/i)
  })

  it('diz o prazo, a base e a entrega dos registros de acesso, e o prazo do contato comercial', () => {
    abrir('/privacidade')

    const acesso = screen.getByText('Registros de acesso.').closest('p')
    expect(acesso).toHaveTextContent('Marco Civil da Internet, art. 15')
    expect(acesso).toHaveTextContent('por seis meses')
    expect(acesso).toHaveTextContent('só são entregues por ordem judicial')
    const [base, prazo] = screen.getAllByText('Contato comercial:').map((titulo) => titulo.closest('li'))
    expect(base).toHaveTextContent('com base no legítimo interesse')
    expect(prazo).toHaveTextContent('seis meses depois do último contato')
  })

  it.each([
    ['o operador', ana],
    ['o administrador', bia],
  ])('%s chega ao aviso e aos termos pelo rodapé e volta ao aplicativo', (_, identidade) => {
    entrarComo(identidade)
    abrir('/')
    // A entrada leva ao PDV ou ao caixa; a barra de navegação é o que prova estar no aplicativo.
    expect(screen.getByRole('navigation', { name: 'Principal' })).toBeInTheDocument()

    fireEvent.click(within(screen.getByRole('contentinfo')).getByRole('link', { name: 'Aviso de privacidade' }))
    expect(screen.getByRole('heading', { level: 1, name: 'Aviso de privacidade' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Voltar para o acesso' })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('link', { name: 'Voltar para o aplicativo' }))
    expect(screen.getByRole('navigation', { name: 'Principal' })).toBeInTheDocument()

    fireEvent.click(within(screen.getByRole('contentinfo')).getByRole('link', { name: 'Termos de uso' }))
    expect(screen.getByRole('heading', { level: 1, name: 'Termos de uso' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Aceito os termos' })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('link', { name: 'Voltar para o aplicativo' }))
    expect(screen.getByRole('navigation', { name: 'Principal' })).toBeInTheDocument()
  })
})
