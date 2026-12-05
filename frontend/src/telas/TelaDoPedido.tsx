import { useCallback, useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { cadastro, type Produto } from '../api/cadastro'
import type { SessaoCaixa } from '../api/caixa'
import { ChamadaInterrompida, SemConexao } from '../api/cliente'
import { comServidor as alcancaOServidor } from '../api/conexao'
import type { UsoDaLeitura } from '../api/importacao'
import { lembrarPedidoLigado, pedidos, type RascunhoDoPedido } from '../api/pedidos'
import { hojeNoBalcao } from '../dataDoBalcao'
import { contagem, moeda } from '../formatos'
import { caixaPodeTerMudado, criarCaixaLocal } from '../offline/caixaLocal'
import { exigirInteiraNaUnidade, recusaDaQuantidade, valorBrutoEmCentavos } from '../offline/raizDaVenda'
import { criarVendaLocal } from '../offline/vendaLocal'
import { somenteLeitura } from '../shell/avisoDoPlano'
import { useContextoDoShell } from '../shell/ContextoDoShell'
import { useConexao } from '../shell/useConexao'
import { useSessao } from '../sessao/useSessao'
import { catalogoDoPedido, MAXIMO_DO_CATALOGO } from './catalogoDoPedido'
import { erroDeCadastro } from './erroDeCadastro'
import { ErroDoCampo, Mensagem } from './Mensagem'
import { TituloComAjuda } from './TituloComAjuda'
import { AJUDA } from './textosDeAjuda'

const caixa = criarCaixaLocal()
const vendas = criarVendaLocal()

/** O tamanho do texto do pedido que o servidor aceita, depois de aparado. */
const TAMANHO_DO_TEXTO = 2_000

/** O que a tela Vender mostra quando a comanda do pedido volta para a lista dela. */
export type AvisoDoPedido = { tipo: 'sucesso' | 'info'; texto: string }

/**
 * Um item do pedido, como a conferência o mostra e o operador o corrige. A quantidade é texto, como no
 * campo do Vender, e só vira número ao conferir e ao lançar.
 */
type LinhaDaConferencia = {
  /** O id do item na venda, fixado na leitura: repetir a criação não lança o mesmo item duas vezes. */
  itemId: string
  produto: Produto
  quantidade: string
  trecho: string
  pendenciasLidas: string[]
  /**
   * Por que o trecho não confirma o item, como o servidor conferiu na leitura. Não é pendência: não muda
   * com a correção da quantidade, e quem confere marca o item sem editar nada.
   */
  avisos: string[]
  /** Depois da primeira correção, a pendência passa a ser a do que está no campo. */
  editada: boolean
  /** A escolha de quem confere; nula enquanto ninguém tocou na caixa, e aí vale a marcação inicial. */
  incluir: boolean | null
}

type Conferencia = {
  linhas: LinhaDaConferencia[]
  naoAchados: string[]
  limiteAtingido: boolean
  /** Quantos itens ativos o catálogo tinha, quando passou do máximo e parte dele não foi à leitura. */
  catalogoCortadoDe: number | null
}

/** A criação começada: a comanda, depois do início, e os itens já lançados nela. */
type Criacao = { vendaId: string; lancados: string[] }

/** A quantidade não é dinheiro: tem três casas, para o que se vende por peso. */
function numero(texto: string): number { return Number(texto.trim().replace(',', '.')) }

function noCampo(quantidade: number | null): string {
  return quantidade === null ? '' : String(quantidade).replace('.', ',')
}

function contar(itens: number): string {
  return itens === 1 ? '1 item' : `${contagem.format(itens)} itens`
}

function paraConferencia(rascunho: RascunhoDoPedido, enviados: Produto[], cortadoDe: number | null): Conferencia {
  return {
    linhas: rascunho.itens.flatMap((lido) => {
      // A posição é a da lista enviada, que o servidor já conferiu; sem produto nela, não há o que lançar.
      const produto = enviados[lido.posicao - 1]
      if (!produto) return []
      return [{
        itemId: crypto.randomUUID(), produto, quantidade: noCampo(lido.quantidade), trecho: lido.trecho,
        pendenciasLidas: lido.pendencias, avisos: lido.avisos ?? [], editada: false, incluir: null,
      }]
    }),
    naoAchados: rascunho.naoAchados.map((naoAchado) => naoAchado.trecho),
    limiteAtingido: rascunho.limiteAtingido,
    catalogoCortadoDe: cortadoDe,
  }
}

/**
 * O que impede lançar a linha como ela está: a regra da quantidade do item da venda, a mesma do Vender
 * com e sem rede. Antes da primeira correção, vale a pendência que o servidor apontou na leitura.
 */
function pendencias(linha: LinhaDaConferencia): string[] {
  if (!linha.editada && linha.pendenciasLidas.length > 0) return linha.pendenciasLidas
  const quantidade = numero(linha.quantidade)
  const recusa = recusaDaQuantidade(quantidade)
  if (recusa) return [recusa]
  try {
    exigirInteiraNaUnidade(linha.produto.nome, linha.produto.unidade, quantidade)
  } catch (falha) {
    return [(falha as Error).message]
  }
  return []
}

function subtotalEmCentavos(linha: LinhaDaConferencia): number {
  return valorBrutoEmCentavos(Math.round(numero(linha.quantidade) * 1000), Math.round(linha.produto.preco * 100))
}

export function TelaDoPedido() {
  const { identidade } = useSessao()
  const { definirVendaAberta, relerOCaixa } = useContextoDoShell()
  const conexao = useConexao()
  const navegar = useNavigate()
  const chaveDaConta = identidade ? `${identidade.contaId}:${identidade.usuarioId}` : ''
  const soLeitura = somenteLeitura(identidade, hojeNoBalcao())
  const [carregando, setCarregando] = useState(true)
  const [releituraDoCaixa, setReleituraDoCaixa] = useState(0)
  const [sessao, setSessao] = useState<SessaoCaixa>()
  const [produtos, setProdutos] = useState<Produto[] | null>(null)
  const [uso, setUso] = useState<UsoDaLeitura | null>(null)
  const [texto, setTexto] = useState('')
  const [lendo, setLendo] = useState(false)
  const [conferencia, setConferencia] = useState<Conferencia | null>(null)
  const [criacao, setCriacao] = useState<Criacao | null>(null)
  const [criando, setCriando] = useState(false)
  const [erro, setErro] = useState<string | null>(null)
  const [informacao, setInformacao] = useState<string | null>(null)
  const desistencia = useRef<AbortController | null>(null)
  const tituloDaConferencia = useRef<HTMLHeadingElement>(null)

  // A comanda nasce no caixa aberto de quem lê; sem ele, a tela manda abrir o caixa e não chama o servidor.
  useEffect(() => {
    let vivo = true
    caixa.abertaDoOperadorAtual()
      .then((aberta) => { if (vivo) setSessao(aberta) })
      .catch((falha) => { if (vivo) setErro(erroDeCadastro(falha)) })
      .finally(() => { if (vivo) setCarregando(false) })
    return () => { vivo = false }
  }, [releituraDoCaixa])

  // O catálogo ativo, também o guardado no aparelho: é dele que a comanda tira o preço.
  useEffect(() => {
    let vivo = true
    cadastro.produtos()
      .then((lista) => { if (vivo) setProdutos(lista) })
      .catch((falha) => { if (vivo) { setProdutos([]); setErro(erroDeCadastro(falha)) } })
    return () => { vivo = false }
  }, [])

  const lerUso = useCallback(async () => {
    try {
      const atual = await pedidos.uso()
      setUso(atual)
      if (chaveDaConta) lembrarPedidoLigado(chaveDaConta, atual.ligado)
    } catch {
      // Sem a resposta, a tela continua oferecendo a leitura, e a recusa vem dela.
    }
  }, [chaveDaConta])

  // O uso do dia vem do servidor; sem ele, a tela espera a rede voltar para perguntar.
  useEffect(() => {
    if (conexao === 'com-servidor' && sessao && !soLeitura && uso === null) queueMicrotask(() => void lerUso())
  }, [conexao, sessao, soLeitura, uso, lerUso])

  // Ao sair da tela no meio da leitura, a espera acaba junto.
  useEffect(() => () => desistencia.current?.abort(), [])

  // Enquanto há conferência, o Shell não oferece a versão nova: a recarga perderia a leitura, que não fica guardada.
  const comConferencia = conferencia !== null
  useEffect(() => {
    definirVendaAberta(comConferencia)
    return () => definirVendaAberta(false)
  }, [comConferencia, definirVendaAberta])

  useEffect(() => {
    if (comConferencia) tituloDaConferencia.current?.focus()
  }, [comConferencia])

  async function ler() {
    if (!produtos) return
    setErro(null)
    setInformacao(null)
    const controle = new AbortController()
    desistencia.current = controle
    setLendo(true)
    const { itens: enviados, cortado } = catalogoDoPedido(produtos, texto)
    try {
      const rascunho = await pedidos.lerTexto(texto,
        enviados.map((produto) => ({ nome: produto.nome, unidade: produto.unidade })), controle.signal)
      if (rascunho.itens.length === 0 && rascunho.naoAchados.length === 0) {
        // Sem nada para conferir, o texto fica no campo, para quem colou outra coisa por engano ver o que mandou.
        setInformacao('A leitura não achou nenhum item no texto. Confira se colou o pedido, ou lance os itens à mão no Vender.')
      } else {
        setTexto('')
        setConferencia(paraConferencia(rascunho, enviados, cortado ? produtos.length : null))
      }
    } catch (falha) {
      if (falha instanceof ChamadaInterrompida) {
        setInformacao('Leitura interrompida. Se ela já tinha chegado ao servidor, conta no limite do dia.')
      } else {
        setErro(erroDeCadastro(falha))
      }
    } finally {
      desistencia.current = null
      setLendo(false)
      void lerUso()
    }
  }

  function mudarQuantidade(itemId: string, valor: string) {
    setConferencia((atual) => atual && {
      ...atual,
      linhas: atual.linhas.map((linha) => linha.itemId === itemId ? { ...linha, quantidade: valor, editada: true } : linha),
    })
  }

  function marcar(itemId: string, incluir: boolean) {
    setConferencia((atual) => atual && {
      ...atual,
      linhas: atual.linhas.map((linha) => linha.itemId === itemId ? { ...linha, incluir } : linha),
    })
  }

  const linhas = (conferencia?.linhas ?? []).map((linha) => {
    const doItem = pendencias(linha)
    // Vem marcado o item sem pendência nem aviso. O pendente só se marca depois de corrigido; o de aviso vem
    // desmarcado, porque o trecho não o confirma, e entra com um toque de quem confere.
    const incluir = doItem.length === 0 && (linha.incluir ?? linha.avisos.length === 0)
    return { linha, pendencias: doItem, incluir }
  })
  const aLancar = linhas.filter((linha) => linha.incluir)
  const totalEmCentavos = aLancar.reduce((soma, { linha }) => soma + subtotalEmCentavos(linha), 0)

  /**
   * A comanda nasce pelos gestos de sempre da venda, com rede ou sem: o início no caixa aberto e um item por
   * linha, com o preço do catálogo. O id de cada item foi fixado na leitura, então Continuar a criação, depois
   * de uma falha no meio, lança só o que falta, e o servidor responde o item que já tinha gravado.
   */
  async function criarComanda() {
    if (!sessao || !conferencia) return
    setErro(null)
    setInformacao(null)
    setCriando(true)
    let vendaId = criacao?.vendaId
    const lancados = new Set(criacao?.lancados ?? [])
    try {
      if (vendaId === undefined) {
        vendaId = (await vendas.iniciar(sessao.id)).id
        setCriacao({ vendaId, lancados: [] })
      }
      for (const { linha } of aLancar) {
        if (lancados.has(linha.itemId)) continue
        await vendas.adicionarItem(vendaId, linha.produto, numero(linha.quantidade), 0, linha.itemId)
        lancados.add(linha.itemId)
        setCriacao({ vendaId, lancados: [...lancados] })
      }
    } catch (falha) {
      setCriando(false)
      if (vendaId === undefined) {
        // A recusa do início: nada foi criado. Recusado porque o caixa mudou, como fechado noutro aparelho, a
        // tela relê o caixa, e a faixa do alto também.
        setErro(erroDeCadastro(falha))
        if (caixaPodeTerMudado(falha)) {
          relerOCaixa()
          setReleituraDoCaixa((anterior) => anterior + 1)
        }
        return
      }
      const motivo = falha instanceof SemConexao ? 'O servidor não respondeu.' : erroDeCadastro(falha)
      setErro(`${motivo} A comanda foi começada com ${lancados.size} de ${contar(aLancar.length)}. Toque em `
        + 'Continuar a criação para lançar o que falta; o item já lançado não se repete.')
      return
    }
    // O sinal é lido depois da gravação: a comanda que ficou sem resposta foi para a fila do aparelho.
    const aviso: AvisoDoPedido = alcancaOServidor()
      ? { tipo: 'sucesso', texto: `Comanda do pedido criada com ${contar(aLancar.length)}. Ela está em Vendas deste caixa, para retomar.` }
      : { tipo: 'info', texto: `Comanda do pedido guardada neste aparelho com ${contar(aLancar.length)}, aguardando sincronização. Ela está em Vendas deste caixa, para retomar.` }
    setConferencia(null)
    navegar('/vender', { state: { avisoDoPedido: aviso } })
  }

  const semServidor = conexao !== 'com-servidor'
  const desligado = uso !== null && !uso.ligado
  const esgotado = uso !== null && uso.restantesHoje === 0
  const semCatalogo = produtos !== null && produtos.length === 0
  const tamanho = texto.trim().length
  const longo = tamanho > TAMANHO_DO_TEXTO
  const podeLer = !semServidor && !esgotado && !lendo && produtos !== null && !semCatalogo && tamanho > 0 && !longo
  const motivo = semServidor ? 'A leitura volta com a internet.'
    : esgotado ? `As ${uso?.teto ?? 50} leituras de hoje já foram usadas. A leitura volta amanhã.`
      : semCatalogo ? 'Cadastre os itens em Produtos antes de ler um pedido.' : ''
  const congelada = criacao !== null || criando

  let corpo
  if (carregando) {
    corpo = <p>Carregando...</p>
  } else if (soLeitura) {
    corpo = <p>Com a Conta só leitura, vender volta depois do pagamento do plano.</p>
  } else if (!sessao) {
    corpo = <>
      <p>Abra o seu caixa para ler um pedido.</p>
      <p><Link className="botao" to="/caixa">Ir ao caixa</Link></p>
    </>
  } else if (conferencia) {
    corpo = <>
      <h3 ref={tituloDaConferencia} tabIndex={-1}>Conferência</h3>
      {linhas.length > 0 && <p>{contar(linhas.length)} do catálogo. Confira o item e a quantidade de cada um; o que tem aviso vem
        desmarcado, para conferir no pedido, e o que tem pendência só entra depois de corrigido.</p>}
      {conferencia.catalogoCortadoDe !== null && <p className="mensagem-info">
        O catálogo tem {contagem.format(conferencia.catalogoCortadoDe)} itens ativos, e a leitura recebeu {contagem.format(MAXIMO_DO_CATALOGO)}: primeiro
        os parecidos com o pedido. Se faltar um item, lance pela busca do Vender.</p>}
      {conferencia.limiteAtingido && <p className="mensagem-info">
        A leitura chegou ao máximo de itens por pedido. Se o pedido tinha mais, lance o resto pela busca do Vender.</p>}
      <ul className="cadastro__lista">
        {linhas.map(({ linha, pendencias: doItem, incluir }) => {
          const id = `pedido-${linha.itemId}`
          const unidade = linha.produto.unidade?.trim()
          return <li key={linha.itemId} className="cadastro__item pedido__item">
            <label className="importacao__marca">
              <input type="checkbox" checked={incluir} disabled={doItem.length > 0 || congelada}
                aria-label={`Incluir ${linha.produto.nome}`}
                aria-describedby={linha.avisos.length > 0 ? `${id}-aviso` : undefined}
                onChange={(evento) => marcar(linha.itemId, evento.target.checked)} />
              Incluir
            </label>
            <p className="pedido__produto"><strong>{linha.produto.nome}</strong> · {moeda.format(linha.produto.preco)}</p>
            <div className="campo pedido__quantidade">
              <label className="campo__rotulo" htmlFor={`${id}-quantidade`}>Quantidade{unidade ? ` (${unidade})` : ''}</label>
              <input id={`${id}-quantidade`} className="campo__entrada" inputMode="decimal" autoComplete="off"
                value={linha.quantidade} disabled={congelada}
                aria-invalid={doItem.length > 0} aria-describedby={doItem.length > 0 ? `${id}-pendencia` : undefined}
                onChange={(evento) => mudarQuantidade(linha.itemId, evento.target.value)} />
              <ErroDoCampo id={`${id}-pendencia`} texto={doItem.join(' ') || undefined} />
            </div>
            {linha.trecho && <p className="pedido__trecho">No pedido: {linha.trecho}</p>}
            {linha.avisos.length > 0 && <p id={`${id}-aviso`} className="pedido__aviso">{linha.avisos.join(' ')}</p>}
            {doItem.length === 0 && <p className="pedido__subtotal">Subtotal: {moeda.format(subtotalEmCentavos(linha) / 100)}</p>}
          </li>
        })}
      </ul>
      {conferencia.naoAchados.length > 0 && <>
        <h3>Não achados no catálogo</h3>
        <p>Depois de criar a comanda, lance estes pela busca do Vender.</p>
        <ul className="pedido__nao-achados">
          {conferencia.naoAchados.map((trecho, indice) => <li key={`${indice}-${trecho}`}>{trecho}</li>)}
        </ul>
      </>}
      <p className="pedido__total">Total da comanda: {moeda.format(totalEmCentavos / 100)}</p>
      <Mensagem tipo="erro" texto={erro} />
      <div className="cadastro__acoes">
        <button className="botao" type="button" disabled={aLancar.length === 0 || criando} onClick={() => void criarComanda()}>
          {criando ? 'Criando...' : criacao ? 'Continuar a criação' : `Criar comanda com ${contar(aLancar.length)}`}
        </button>
      </div>
    </>
  } else if (desligado) {
    corpo = <p className="mensagem-info">A leitura do pedido não está disponível neste servidor. Lance os itens à mão no Vender.</p>
  } else {
    corpo = <>
      {uso !== null && !esgotado && <p className="cadastro__apoio">
        {uso.restantesHoje === 1 ? '1 leitura restante' : `${uso.restantesHoje} leituras restantes`} hoje.</p>}
      <div className="cadastro__formulario">
        <div className="campo">
          <label className="campo__rotulo" htmlFor="pedido-texto">Texto do pedido</label>
          <textarea id="pedido-texto" className="campo__entrada importacao__texto" rows={8} value={texto}
            aria-invalid={longo} aria-describedby={longo ? 'pedido-texto-erro' : undefined}
            onChange={(evento) => setTexto(evento.target.value)} />
          <ErroDoCampo id="pedido-texto-erro" texto={longo
            ? `O texto tem ${contagem.format(tamanho)} caracteres; o limite é ${contagem.format(TAMANHO_DO_TEXTO)}. Cole só a parte do pedido.`
            : undefined} />
        </div>
        <button className="botao" type="button" disabled={!podeLer} onClick={() => void ler()}>
          {lendo ? 'Lendo...' : 'Ler o pedido'}
        </button>
      </div>
    </>
  }

  return (
    <section className="cadastro pedido">
      <div className="cadastro__topo">
        <div><TituloComAjuda titulo="Ler pedido colado" ajuda={AJUDA.pedido} />
          <p>A leitura propõe os itens do catálogo; a comanda só é criada depois da sua conferência.</p></div>
        <Link className="botao botao--secundario" to="/vender">Voltar ao Vender</Link>
      </div>

      {!conferencia && <Mensagem tipo="erro" texto={erro} />}
      <Mensagem tipo="info" texto={informacao} />

      {corpo}

      {/* Sempre montados, para o leitor de tela anunciar quando o texto muda. */}
      {!conferencia && sessao && !soLeitura && !desligado && <>
        <p className="importacao__motivo" role="status">{motivo}</p>
        <p className="importacao__andamento" role="status">{lendo ? 'Lendo o pedido. Pode levar até dois minutos.' : ''}</p>
        {lendo && <button className="botao botao--secundario" type="button" onClick={() => desistencia.current?.abort()}>Desistir</button>}
      </>}
    </section>
  )
}
