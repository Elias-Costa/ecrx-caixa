import { useCallback, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { cadastro, type TipoProduto } from '../api/cadastro'
import { ChamadaInterrompida } from '../api/cliente'
import { comServidor } from '../api/conexao'
import { importacao, lembrarLigado, type ItemLido, type UsoDaLeitura } from '../api/importacao'
import { lerDinheiro, valorNoCampo } from '../formatos'
import { useConexao } from '../shell/useConexao'
import { useSessao } from '../sessao/useSessao'
import { paraBusca } from '../textoDeBusca'
import { erroDeCadastro } from './erroDeCadastro'
import { Mensagem } from './Mensagem'
import { reduzirFoto } from './reduzirFoto'
import { ROTULO_CURTO_DO_TIPO } from './rotulos'
import { TituloComAjuda } from './TituloComAjuda'
import { AJUDA } from './textosDeAjuda'

/** O tamanho do texto colado que o servidor aceita. */
const TAMANHO_DO_TEXTO = 10_000

/**
 * Um item lido, como a revisão o mostra e o administrador o corrige. Os campos são texto, como no
 * formulário de produto, e o preço só vira número ao cadastrar.
 */
type ItemEmRevisao = {
  chave: number
  nome: string
  preco: string
  unidade: string
  categoria: string
  tipo: TipoProduto
  pendenciasLidas: string[]
  avisosLidos: string[]
  /** Depois da primeira correção, as pendências e os avisos passam a ser os do que está nos campos. */
  editado: boolean
  /** A escolha de quem revisa; nula enquanto ninguém tocou na caixa, e aí vale a marcação inicial. */
  marcado: boolean | null
  /** A recusa do cadastro deste item, com o texto do servidor. */
  recusa: string | null
}

let proximaChave = 1

function paraRevisao(lido: ItemLido): ItemEmRevisao {
  const item: ItemEmRevisao = {
    chave: proximaChave++,
    nome: lido.nome,
    preco: lido.preco === null || lido.preco === undefined ? '' : valorNoCampo(lido.preco),
    unidade: lido.unidade ?? '',
    categoria: lido.categoria ?? '',
    tipo: lido.tipo,
    pendenciasLidas: lido.pendencias,
    avisosLidos: lido.avisos,
    editado: false,
    marcado: null,
    recusa: null,
  }
  return item
}

/**
 * O que impede cadastrar o item como ele está nos campos: os mesmos limites do formulário de produto,
 * que o servidor confere de novo. Antes da primeira correção, valem as pendências que o servidor
 * apontou na leitura, que dizem o que foi lido de errado.
 */
function pendencias(item: ItemEmRevisao): string[] {
  const atuais: string[] = []
  const nome = item.nome.trim()
  if (!nome) atuais.push('Informe o nome.')
  else if (nome.length > 120) atuais.push(`O nome tem ${nome.length} caracteres; o limite é 120.`)
  if (lerDinheiro(item.preco.trim()) === null) atuais.push('Informe um preço válido com até duas casas decimais.')
  const categoria = item.categoria.trim()
  if (categoria.length > 60) atuais.push(`A categoria tem ${categoria.length} caracteres; o limite é 60.`)
  const unidade = item.unidade.trim()
  if (unidade.length > 60) atuais.push(`A unidade tem ${unidade.length} caracteres; o limite é 60.`)
  if (!item.editado && item.pendenciasLidas.length > 0) return item.pendenciasLidas
  return atuais
}

function avisos(item: ItemEmRevisao, nomesDoCatalogo: Set<string>, nomesDaRevisao: Map<string, number>): string[] {
  const lista = item.editado
    ? (lerDinheiro(item.preco.trim()) === 0 ? ['Preço zero. Confira se o item é cortesia ou se faltou o preço.'] : [])
    : [...item.avisosLidos]
  const nome = paraBusca(item.nome)
  // A mesma comparação do aviso de nome repetido no formulário: sem acento nem maiúscula.
  if (nome && nomesDoCatalogo.has(nome)) lista.push('Já existe um item ativo com este nome.')
  if (nome && (nomesDaRevisao.get(nome) ?? 0) > 1) lista.push('Este nome aparece mais de uma vez nesta revisão.')
  return lista
}

function contar(itens: number, singular: string, plural: string): string {
  return itens === 1 ? `1 ${singular}` : `${itens} ${plural}`
}

export function TelaDeImportacao() {
  const { identidade } = useSessao()
  const conexao = useConexao()
  const chaveDaConta = identidade ? `${identidade.contaId}:${identidade.usuarioId}` : ''
  const [uso, setUso] = useState<UsoDaLeitura | null>(null)
  const [nomesDoCatalogo, setNomesDoCatalogo] = useState<Set<string>>(new Set())
  const [foto, setFoto] = useState<File | null>(null)
  const [texto, setTexto] = useState('')
  const [lendo, setLendo] = useState<'foto' | 'texto' | null>(null)
  const [itens, setItens] = useState<ItemEmRevisao[]>([])
  const [cadastrando, setCadastrando] = useState(false)
  const [erro, setErro] = useState<string | null>(null)
  const [informacao, setInformacao] = useState<string | null>(null)
  const [sucesso, setSucesso] = useState<string | null>(null)
  const desistencia = useRef<AbortController | null>(null)
  const campoDaFoto = useRef<HTMLInputElement>(null)

  const lerUso = useCallback(async () => {
    try {
      const atual = await importacao.uso()
      setUso(atual)
      if (chaveDaConta) lembrarLigado(chaveDaConta, atual.ligado)
    } catch {
      // Sem a resposta, a tela continua oferecendo a leitura, e a recusa vem dela.
    }
  }, [chaveDaConta])

  // O uso do dia vem do servidor; sem ele, a tela espera a rede voltar para perguntar.
  useEffect(() => {
    if (conexao === 'com-servidor' && uso === null) queueMicrotask(() => void lerUso())
  }, [conexao, uso, lerUso])

  // O catálogo da Conta, também o guardado no aparelho, para marcar o item repetido.
  useEffect(() => {
    let vivo = true
    cadastro.produtos()
      .then((produtos) => { if (vivo) setNomesDoCatalogo(new Set(produtos.map((produto) => paraBusca(produto.nome)))) })
      .catch(() => undefined)
    return () => { vivo = false }
  }, [])

  // Ao sair da tela no meio da leitura, a espera acaba junto.
  useEffect(() => () => desistencia.current?.abort(), [])

  function limparMensagens() {
    setErro(null)
    setInformacao(null)
    setSucesso(null)
  }

  async function ler(entrada: 'foto' | 'texto') {
    limparMensagens()
    const controle = new AbortController()
    desistencia.current = controle
    setLendo(entrada)
    try {
      const rascunho = entrada === 'foto'
        ? await importacao.lerFoto(await reduzirFoto(foto as File), controle.signal)
        : await importacao.lerTexto(texto, controle.signal)
      const novos = rascunho.itens.map(paraRevisao)
      setItens((atuais) => [...atuais, ...novos])
      if (entrada === 'foto') {
        setFoto(null)
        if (campoDaFoto.current) campoDaFoto.current.value = ''
      } else {
        setTexto('')
      }
      if (novos.length === 0) setInformacao('A leitura não achou nenhum item com preço. Tente uma foto mais nítida, ou cole o texto.')
      else if (rascunho.limiteAtingido) {
        setInformacao(`A leitura chegou a ${contar(novos.length, 'item', 'itens')}, o máximo por envio. Se a foto ou o texto tinha mais, envie o resto em outra leitura.`)
      }
    } catch (falha) {
      if (falha instanceof ChamadaInterrompida) {
        setInformacao('Leitura interrompida. Se ela já tinha chegado ao servidor, conta no limite do dia.')
      } else {
        setErro(erroDeCadastro(falha))
      }
    } finally {
      desistencia.current = null
      setLendo(null)
      void lerUso()
    }
  }

  function mudar(chave: number, campo: 'nome' | 'preco' | 'unidade' | 'categoria' | 'tipo', valor: string) {
    setItens((atuais) => atuais.map((item) => item.chave === chave
      ? { ...item, [campo]: valor, editado: true, recusa: null } : item))
  }

  function marcar(chave: number, marcado: boolean) {
    setItens((atuais) => atuais.map((item) => item.chave === chave ? { ...item, marcado } : item))
  }

  const nomesDaRevisao = new Map<string, number>()
  for (const item of itens) {
    const nome = paraBusca(item.nome)
    if (nome) nomesDaRevisao.set(nome, (nomesDaRevisao.get(nome) ?? 0) + 1)
  }
  const revisao = itens.map((item) => {
    const doItem = pendencias(item)
    const doNome = avisos(item, nomesDoCatalogo, nomesDaRevisao)
    // Vem marcado o item claro; o duvidoso espera um toque, e o que veio pendente também, depois de
    // corrigido. O pendente agora não se marca.
    const marcado = doItem.length === 0
      && (item.marcado ?? (item.pendenciasLidas.length === 0 && doNome.length === 0))
    return { item, pendencias: doItem, avisos: doNome, marcado }
  })
  const aCadastrar = revisao.filter((linha) => linha.marcado)

  async function cadastrar() {
    limparMensagens()
    setCadastrando(true)
    let cadastrados = 0
    let guardados = 0
    let recusados = 0
    for (const { item } of aCadastrar) {
      try {
        await cadastro.criarProduto({
          tipo: item.tipo,
          nome: item.nome.trim(),
          preco: lerDinheiro(item.preco.trim()) as number,
          codigo: null,
          categoria: item.categoria.trim() || null,
          unidade: item.unidade.trim() || null,
          atributos: {},
        })
        // O sinal é lido depois da gravação: a que ficou sem resposta foi para a fila do aparelho.
        if (comServidor()) cadastrados++
        else guardados++
        setItens((atuais) => atuais.filter((atual) => atual.chave !== item.chave))
      } catch (falha) {
        recusados++
        setItens((atuais) => atuais.map((atual) => atual.chave === item.chave
          ? { ...atual, recusa: erroDeCadastro(falha) } : atual))
      }
    }
    setCadastrando(false)
    if (cadastrados > 0) setSucesso(`${contar(cadastrados, 'item cadastrado', 'itens cadastrados')}.`)
    if (guardados > 0) {
      setInformacao(`${contar(guardados, 'item guardado', 'itens guardados')} neste aparelho, aguardando sincronização.`)
    }
    if (recusados > 0) {
      setErro(`${contar(recusados, 'item não foi cadastrado', 'itens não foram cadastrados')}. Confira a mensagem em cada um.`)
    }
  }

  const semServidor = conexao !== 'com-servidor'
  const esgotado = uso !== null && uso.restantesHoje === 0
  const desligado = uso !== null && !uso.ligado
  const podeLer = !semServidor && !esgotado && lendo === null && !cadastrando
  const motivo = semServidor ? 'A leitura volta com a internet.'
    : esgotado ? `Os ${uso?.teto ?? 20} envios de hoje já foram usados. A leitura volta amanhã.` : ''

  return (
    <section className="cadastro importacao">
      <div className="cadastro__topo">
        <div><TituloComAjuda titulo="Cadastrar por foto ou texto" ajuda={AJUDA.importacao} />
          <p>Os itens lidos chegam para revisão; só entra no catálogo o que você confirmar.</p></div>
        <Link className="botao botao--secundario" to="/produtos">Voltar para Produtos</Link>
      </div>

      <Mensagem tipo="erro" texto={erro} />
      <Mensagem tipo="info" texto={informacao} />
      <Mensagem tipo="sucesso" texto={sucesso} />

      {desligado ? <p className="mensagem-info">O cadastro por foto ou texto não está disponível neste servidor. Cadastre os itens à mão em Produtos.</p> : <>
        {uso !== null && !esgotado && <p className="cadastro__apoio">{contar(uso.restantesHoje, 'leitura restante', 'leituras restantes')} hoje.</p>}
        <div className="importacao__entradas">
          <div className="cadastro__formulario importacao__entrada">
            <h3>Pela foto</h3>
            <div className="campo">
              <label className="campo__rotulo" htmlFor="importacao-foto">Foto do cardápio ou do quadro de preços</label>
              <input ref={campoDaFoto} id="importacao-foto" className="campo__entrada" type="file" accept="image/*"
                onChange={(evento) => setFoto(evento.target.files?.[0] ?? null)} />
            </div>
            <button className="botao" type="button" disabled={!podeLer || foto === null} onClick={() => void ler('foto')}>
              {lendo === 'foto' ? 'Lendo...' : 'Ler a foto'}
            </button>
          </div>
          <div className="cadastro__formulario importacao__entrada">
            <h3>Pelo texto</h3>
            <div className="campo">
              <label className="campo__rotulo" htmlFor="importacao-texto">Lista ou mensagem com os preços</label>
              <textarea id="importacao-texto" className="campo__entrada importacao__texto" rows={8} maxLength={TAMANHO_DO_TEXTO}
                value={texto} onChange={(evento) => setTexto(evento.target.value)} />
            </div>
            <button className="botao" type="button" disabled={!podeLer || texto.trim() === ''} onClick={() => void ler('texto')}>
              {lendo === 'texto' ? 'Lendo...' : 'Ler o texto'}
            </button>
          </div>
        </div>
        {/* Sempre montados, para o leitor de tela anunciar quando o texto muda. */}
        <p className="importacao__motivo" role="status">{motivo}</p>
        <p className="importacao__andamento" role="status">
          {lendo === 'foto' ? 'Lendo a foto. Pode levar até dois minutos.'
            : lendo === 'texto' ? 'Lendo o texto. Pode levar até dois minutos.' : ''}
        </p>
        {lendo !== null && <button className="botao botao--secundario" type="button" onClick={() => desistencia.current?.abort()}>Desistir</button>}
      </>}

      {itens.length > 0 && <>
        <h3>Revisão</h3>
        <p>{contar(itens.length, 'item lido', 'itens lidos')}. Os que têm aviso vêm desmarcados; os que têm pendência só se marcam depois de corrigidos.</p>
        <ul className="cadastro__lista">
          {revisao.map(({ item, pendencias: doItem, avisos: doNome, marcado }) => {
            const id = `importacao-${item.chave}`
            return <li key={item.chave} className="cadastro__item importacao__item">
              <label className="importacao__marca">
                <input type="checkbox" checked={marcado} disabled={doItem.length > 0 || cadastrando}
                  aria-label={`Cadastrar ${item.nome.trim() || 'item sem nome'}`}
                  onChange={(evento) => marcar(item.chave, evento.target.checked)} />
                Cadastrar
              </label>
              <div className="cadastro__grade importacao__campos">
                <div className="campo"><label className="campo__rotulo" htmlFor={`${id}-nome`}>Nome</label>
                  <input id={`${id}-nome`} className="campo__entrada" value={item.nome} onChange={(evento) => mudar(item.chave, 'nome', evento.target.value)} /></div>
                <div className="campo"><label className="campo__rotulo" htmlFor={`${id}-preco`}>Preço (R$)</label>
                  <input id={`${id}-preco`} className="campo__entrada" inputMode="decimal" autoComplete="off" value={item.preco} onChange={(evento) => mudar(item.chave, 'preco', evento.target.value)} /></div>
                <div className="campo"><label className="campo__rotulo" htmlFor={`${id}-tipo`}>Tipo</label>
                  <select id={`${id}-tipo`} className="campo__entrada" value={item.tipo} onChange={(evento) => mudar(item.chave, 'tipo', evento.target.value)}>
                    {/* O rótulo curto, o da lista de produtos: na grade da revisão, o longo sai cortado. */}
                    <option value="PRODUTO">{ROTULO_CURTO_DO_TIPO.PRODUTO}</option><option value="SERVICO">{ROTULO_CURTO_DO_TIPO.SERVICO}</option>
                  </select></div>
                <div className="campo"><label className="campo__rotulo" htmlFor={`${id}-categoria`}>Categoria (opcional)</label>
                  <input id={`${id}-categoria`} className="campo__entrada" value={item.categoria} onChange={(evento) => mudar(item.chave, 'categoria', evento.target.value)} /></div>
                <div className="campo"><label className="campo__rotulo" htmlFor={`${id}-unidade`}>Unidade (opcional)</label>
                  <input id={`${id}-unidade`} className="campo__entrada" value={item.unidade} onChange={(evento) => mudar(item.chave, 'unidade', evento.target.value)} /></div>
              </div>
              {(doItem.length > 0 || doNome.length > 0) && <div className="importacao__observacoes">
                {doItem.map((texto) => <span key={texto} className="campo__erro">{texto}</span>)}
                {doNome.map((texto) => <span key={texto} className="campo__aviso">{texto}</span>)}
              </div>}
              <Mensagem tipo="erro" texto={item.recusa} />
            </li>
          })}
        </ul>
        <div className="cadastro__acoes">
          <button className="botao" type="button" disabled={aCadastrar.length === 0 || cadastrando} onClick={() => void cadastrar()}>
            {cadastrando ? 'Cadastrando...' : `Cadastrar ${contar(aCadastrar.length, 'item', 'itens')}`}
          </button>
        </div>
      </>}
    </section>
  )
}
