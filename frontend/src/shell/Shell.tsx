import { useCallback, useEffect, useRef, useState, type MouseEvent } from 'react'
import { Link, Outlet, useLocation, useNavigate } from 'react-router'
import { useRegisterSW } from 'virtual:pwa-register/react'
import type { EstadoDaConexao } from '../api/conexao'
import { hojeNoBalcao } from '../dataDoBalcao'
import type { Perfil } from '../sessao/Identidade'
import { useSessao } from '../sessao/useSessao'
import { IdentificacaoDaEmpresa } from '../telas/IdentificacaoDaEmpresa'
import { LinkDasLicencas } from '../telas/LinkDasLicencas'
import { useConfirmacao, type Pergunta } from '../telas/useConfirmacao'
import { useAvisoDaSessao } from './avisoDaSessao'
import { avisoDoPlano } from './avisoDoPlano'
import { useAvisoDoCaixaDeOutroDia } from './caixaDeOutroDia'
import { itensDoMenu } from './menu'
import { Navegacao } from './Navegacao'
import { useCelular } from './useCelular'
import { useConexao } from './useConexao'
import { ContextoDoShellReact } from './ContextoDoShell'
import { FaixaDaVendaRecusada } from './FaixaDaVendaRecusada'
import { SincronizacaoContext, useEnvioAutomatico } from './sincronizacao'

/** As telas do balcão, onde a venda recusada precisa ser dita: é nelas que o caixa é conferido. */
const TELAS_DA_VENDA_RECUSADA = new Set(['/vender', '/caixa'])

/** De quanto em quanto tempo o aplicativo aberto procura a versão nova, além da volta à tela. */
const INTERVALO_DA_PROCURA_DE_VERSAO = 60 * 60 * 1000

/**
 * A moldura de toda tela: quem está operando e em que negócio, a navegação e os avisos que
 * valem para o aplicativo inteiro (sem rede ou sem resposta do servidor, sessão para vencer, fila por
 * enviar, revisão por conferir, versão nova, vencimento e só leitura do plano, caixa aberto desde outro dia), a venda recusada
 * nas telas do balcão, o atalho do teclado para o conteúdo e o rodapé com o
 * aviso de privacidade, os termos de uso, as licenças de terceiros e a empresa que oferece o serviço. É também onde a fila do aparelho é enviada sozinha, uma vez para o aplicativo
 * inteiro. Os primeiros passos não ficam aqui: só a tela Caixa os mostra, porque é ela que sabe o
 * que a pessoa já fez.
 */
export function Shell() {
  const { identidade, sair, relerIdentidade } = useSessao()
  const navegar = useNavigate()
  const { pathname } = useLocation()
  const conexao = useConexao()
  const avisoDeVencimento = useAvisoDaSessao(conexao)
  const sincronizacao = useEnvioAutomatico(identidade, sair, pathname, relerIdentidade)
  const quem = identidade ? `${identidade.contaId}:${identidade.usuarioId}` : null
  // Conta os pedidos de releitura do caixa que as telas fazem depois de uma recusa.
  const [releituraDoCaixa, definirReleituraDoCaixa] = useState(0)
  const relerOCaixa = useCallback(() => definirReleituraDoCaixa((atual) => atual + 1), [])
  const caixaDeOutroDia = useAvisoDoCaixaDeOutroDia(quem, sincronizacao.rodada, pathname, releituraDoCaixa)
  // No celular, a tela de venda fica com a barra numa linha só: com o menu em duas linhas, a busca
  // começava perto do fim da tela, onde o teclado virtual a cobre. As outras telas continuam como estão.
  const balcaoNoCelular = useCelular() && pathname === '/vender'
  const [faixaDeContexto, definirFaixa] = useState<string | null>(null)
  const [vendaAberta, definirVendaAberta] = useState(false)
  const [registro, definirRegistro] = useState<ServiceWorkerRegistration>()
  const [confirmar, dialogoDeConfirmacao] = useConfirmacao()
  const conteudo = useRef<HTMLElement>(null)
  const {
    needRefresh: [precisaAtualizar],
    updateServiceWorker,
  } = useRegisterSW({ onRegisteredSW: (_endereco, registration) => definirRegistro(registration) })

  // O navegador só procura a versão nova quando o aplicativo abre ou recarrega: o tablet aberto o
  // expediente inteiro no balcão e o celular que vai e volta do bolso ficariam horas na versão
  // antiga, chamando a API nova. A volta à tela alcança o celular, e o intervalo, o tablet. O
  // onRegisteredSW só entrega o registro, e a procura vive neste efeito: o Shell desmonta nas páginas
  // públicas, e cada montagem registra de novo; presa ao onRegisteredSW, cada uma somaria um
  // intervalo e um ouvinte que nada desliga.
  useEffect(() => {
    if (!registro) return
    // Sem rede a procura falha; a próxima volta ou a próxima hora tenta de novo.
    const procurar = () => { registro.update().catch(() => undefined) }
    const aoVoltarATela = () => { if (document.visibilityState === 'visible') procurar() }
    const intervalo = window.setInterval(procurar, INTERVALO_DA_PROCURA_DE_VERSAO)
    document.addEventListener('visibilitychange', aoVoltarATela)
    return () => {
      window.clearInterval(intervalo)
      document.removeEventListener('visibilitychange', aoVoltarATela)
    }
  }, [registro])

  if (!identidade) return null
  const vencimento = avisoDoPlano(identidade, hojeNoBalcao())

  // O token guardado é o que abre o aplicativo sem rede, e entrar de novo precisa do servidor: sem ele,
  // Sair não tem volta, e o próximo do turno fica sem vender. Com ele, perguntar só ensinaria a confirmar
  // sem ler.
  async function encerrar() {
    if (conexao !== 'com-servidor' && !(await confirmar(perguntaDeSair(conexao, sincronizacao.porEnviar)))) return
    sair()
    navegar('/entrar', { replace: true })
  }

  // O foco vai ao conteúdo sem passar pelo endereço: o # somaria uma entrada ao histórico, e o Voltar
  // seguinte ficaria na mesma tela.
  function pularParaOConteudo(evento: MouseEvent<HTMLAnchorElement>) {
    evento.preventDefault()
    conteudo.current?.focus()
  }

  return (
    <div className="aplicativo">
      {/* Quem usa só o teclado passaria pelo cabeçalho e pelo menu inteiro a cada tela. O atalho
          é o primeiro do Tab e só aparece com o foco; na venda, a busca já começa com o foco e fica com ele. */}
      <a className="atalho-do-conteudo" href="#conteudo" onClick={pularParaOConteudo}>Pular para o conteúdo</a>
      <header className="cabecalho">
        <div className="cabecalho__quem">
          <h1 className="cabecalho__negocio">{identidade.nomeNegocio}</h1>
          <p className="cabecalho__operador">
            {identidade.nome} ({rotuloDoPerfil(identidade.perfil)})
          </p>
        </div>
        {conexao !== 'com-servidor' && (
          <span className="cabecalho__aviso" role="status">
            {conexao === 'sem-rede' ? 'Sem conexão' : 'Sem resposta do servidor'}
          </span>
        )}
        {/* O contêiner fica sempre montado: uma região que nasce junto com o texto pode não ser anunciada. */}
        <div className="cabecalho__regiao" role="status">
          {avisoDeVencimento && <span className="cabecalho__aviso cabecalho__aviso--longo">{avisoDeVencimento}</span>}
        </div>
        {sincronizacao.enviando && (
          <span className="cabecalho__aviso" role="status">
            Enviando
          </span>
        )}
        {!sincronizacao.enviando && sincronizacao.porEnviar > 0 && (
          <Link className="cabecalho__aviso" to="/sincronizacao">
            {sincronizacao.porEnviar} por enviar
          </Link>
        )}
        {sincronizacao.emRevisao > 0 && (
          <Link className="cabecalho__aviso" to="/sincronizacao">
            {sincronizacao.emRevisao} em revisão
          </Link>
        )}
        <button type="button" className="botao botao--secundario" onClick={() => void encerrar()}>
          Sair
        </button>
      </header>
      {dialogoDeConfirmacao}

      {/* As faixas ficam empilhadas num lugar só, no alto de toda tela: mais de uma pode valer ao mesmo
          tempo, como o vencimento do plano e o caixa aberto desde ontem. */}
      <div className="faixas">
      {/* Atualizar recarrega a página, e no meio da venda fecharia a comanda com o cliente no
          balcão, perdendo o que foi digitado e não lançado. Com a venda aberta na tela, a faixa só
          avisa; o botão volta quando ela sai. */}
      {precisaAtualizar && (
        <div className="faixa" role="status">
          {vendaAberta ? <span>Nova versão disponível. Atualize quando a venda terminar.</span> : <>
            <span>Nova versão disponível.</span>
            <button type="button" className="botao" onClick={() => updateServiceWorker(true)}>
              Atualizar
            </button>
          </>}
        </div>
      )}
      {/* O operador também vê o só leitura, mas pagar é do administrador: o botão é só dele. */}
      {vencimento && (
        <div className="faixa faixa--alerta" role="status">
          <span>{vencimento}</span>
          {identidade.perfil === 'ADMIN' && <Link className="botao" to="/plano">Ir ao plano</Link>}
        </div>
      )}
      {/* Só avisa: a venda de hoje continua no caixa aberto, como sempre foi. */}
      {caixaDeOutroDia && (
        <div className="faixa faixa--alerta" role="status">
          <span>{caixaDeOutroDia}</span>
          <Link className="botao" to="/caixa">Ir ao caixa</Link>
        </div>
      )}
      {/* Faixa própria, e não a de contexto: aquela guarda uma frase só, e na comanda com cliente a do
          saldo devedor esconderia esta. */}
      {TELAS_DA_VENDA_RECUSADA.has(pathname) && (
        <FaixaDaVendaRecusada vendas={sincronizacao.vendasRecusadas} administrador={identidade.perfil === 'ADMIN'} />
      )}
      {faixaDeContexto && <div className="faixa" role="status">{faixaDeContexto}</div>}
      </div>

      <Navegacao itens={itensDoMenu(identidade)} compacta={balcaoNoCelular} />

      {/* Fora da ordem do Tab: só recebe o foco do atalho e da troca de tela. */}
      <main id="conteudo" className="conteudo" tabIndex={-1} ref={conteudo}>
        <ContextoDoShellReact.Provider value={{ definirFaixa, definirVendaAberta, relerOCaixa }}>
          <SincronizacaoContext.Provider value={sincronizacao}><Outlet /></SincronizacaoContext.Provider>
        </ContextoDoShellReact.Provider>
      </main>

      {/* Em toda tela, para os dois perfis: o aviso, os termos e as licenças ficam a um toque de quem já entrou, e a
          identificação da empresa alcança a tela Plano, onde se contrata. */}
      <footer className="rodape">
        <p>
          <Link to="/privacidade">Aviso de privacidade</Link> · <Link to="/termos">Termos de uso</Link>
          {' · '}<LinkDasLicencas />
        </p>
        <IdentificacaoDaEmpresa />
      </footer>
    </div>
  )
}

/**
 * O número é o mesmo do cabeçalho, só de quem está saindo. No aparelho dividido por turno pode haver
 * registros de outra pessoa, e por isso a frase diz que são seus.
 */
function perguntaDeSair(conexao: EstadoDaConexao, porEnviar: number): Pergunta {
  const semRede = conexao === 'sem-rede'
  const quando = semRede ? 'a rede voltar' : 'o servidor responder'
  const guardados = porEnviar === 0 ? ''
    : porEnviar === 1 ? ' 1 registro seu continua guardado neste aparelho.'
      : ` ${porEnviar} registros seus continuam guardados neste aparelho.`
  return {
    titulo: semRede ? 'Sair sem rede?' : 'Sair sem resposta do servidor?',
    texto: `Você só entra de novo quando ${quando}.${guardados}`,
    acao: 'Sair',
  }
}

function rotuloDoPerfil(perfil: Perfil): string {
  return perfil === 'ADMIN' ? 'administrador' : 'operador'
}
