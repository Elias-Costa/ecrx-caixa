import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { caixa, type SessaoCaixa } from '../api/caixa'
import { SemConexao } from '../api/cliente'
import { intencaoOnline } from '../api/intencaoOnline'
import { fiado, type Divida } from '../api/fiado'
import type { ComprovanteDeRecebimento, FormaPagamento } from '../api/vendas'
import { diasAteHoje, hojeNoBalcao } from '../dataDoBalcao'
import { dataHora, lerDinheiro, moeda } from '../formatos'
import { normalizarNsu } from '../offline/raizDaVenda'
import { criarVendaLocal } from '../offline/vendaLocal'
import { useSessao } from '../sessao/useSessao'
import { somenteLeitura } from '../shell/avisoDoPlano'
import { CampoDeDinheiro } from './CampoDeDinheiro'
import { mensagemDeCobranca } from './cobrancaDoFiado'
import { erroDeCadastro } from './erroDeCadastro'
import { filtrarPorNome } from './filtroPorNome'
import { Mensagem } from './Mensagem'
import { PixManual } from './QrDoPix'
import { ROTULO_DA_FORMA } from './rotulos'
import { TituloComAjuda } from './TituloComAjuda'
import { AJUDA } from './textosDeAjuda'

// O recebimento continua só com rede. Ele passa pelo aparelho para que o caixa guardado, usado sem
// rede, não fique com o saldo de antes do dinheiro recebido.
const vendas = criarVendaLocal()

/** Onde o erro aparece: na lista, no formulário do recebimento ou junto do comprovante. */
type LugarDoErro = 'tela' | 'recebimento' | 'comprovante'

function textoDoComprovante(c: ComprovanteDeRecebimento, negocio: string): string {
  return [negocio, 'Comprovante de recebimento não fiscal',
    `Cliente: ${c.nomeCliente}`, `Recebido em: ${dataHora.format(new Date(c.recebidoEm))}`,
    `Forma: ${ROTULO_DA_FORMA[c.forma]}`, `Valor recebido: ${moeda.format(c.valor)}`,
    `Saldo da venda após recebimento: ${moeda.format(c.saldoApos)}`,
    `Venda: ${c.vendaId}`, `Recebimento: ${c.recebimentoId}`].join('\n')
}

/** As dívidas de um cliente numa linha só: quem deve em dez vendas aparecia dez vezes. */
type Devedor = { clienteId: string; nomeCliente: string; dividas: Divida[]; totalCentavos: number }

/**
 * A resposta do Cobrar, no cartão do cliente: a cópia feita, ou a falha dela com o texto, para ser
 * copiado à mão. O compartilhamento aberto já é a resposta, e não precisa de frase.
 */
type RespostaDaCobranca =
  | { clienteId: string; copiada: true }
  | { clienteId: string; copiada: false; texto: string }

/**
 * Quem deve mais vem primeiro, e o empate vai pelo nome; dentro de cada cliente, da venda mais antiga
 * para a mais nova, que é a que se cobra antes.
 */
function agruparPorCliente(dividas: Divida[]): Devedor[] {
  const devedores = new Map<string, Devedor>()
  for (const divida of dividas) {
    const devedor = devedores.get(divida.clienteId)
      ?? { clienteId: divida.clienteId, nomeCliente: divida.nomeCliente, dividas: [], totalCentavos: 0 }
    devedor.dividas.push(divida)
    // Em centavos, para a soma de valores de duas casas não juntar o erro do ponto flutuante.
    devedor.totalCentavos += Math.round(divida.saldoDevedor * 100)
    devedores.set(divida.clienteId, devedor)
  }
  for (const devedor of devedores.values()) {
    devedor.dividas.sort((a, b) => Date.parse(a.concluidoEm) - Date.parse(b.concluidoEm))
  }
  return [...devedores.values()].sort((a, b) => b.totalCentavos - a.totalCentavos
    || a.nomeCliente.localeCompare(b.nomeCliente, 'pt-BR'))
}

function emAberto(concluidoEm: string): string {
  const dias = diasAteHoje(new Date(concluidoEm))
  if (dias <= 0) return 'em aberto desde hoje'
  return dias === 1 ? 'em aberto há 1 dia' : `em aberto há ${dias} dias`
}

/** A venda pela data, e não pelo id: é a data que o cliente reconhece quando é cobrado. */
function linhaDaVenda(divida: Divida): string {
  return `Venda de ${dataHora.format(new Date(divida.concluidoEm))}, ${emAberto(divida.concluidoEm)}.`
}

export function TelaDeFiado() {
  const { identidade } = useSessao()
  const [sessao, setSessao] = useState<SessaoCaixa>()
  const [dividas, setDividas] = useState<Divida[]>([])
  const [busca, setBusca] = useState('')
  const [devedorAberto, setDevedorAberto] = useState<string | null>(null)
  const [selecionada, setSelecionada] = useState<Divida>()
  const [valor, setValor] = useState('')
  const [forma, setForma] = useState<FormaPagamento>('DINHEIRO')
  const [nsu, setNsu] = useState('')
  const [comprovante, setComprovante] = useState<ComprovanteDeRecebimento>()
  const [erro, setErro] = useState<{ texto: string; lugar: LugarDoErro }>()
  const [ocupado, setOcupado] = useState(false)
  const [cobranca, setCobranca] = useState<RespostaDaCobranca>()
  // Com o compartilhamento aberto, um segundo toque abriria outro por cima, que o navegador recusa.
  const [cobrando, setCobrando] = useState(false)
  const [carregando, setCarregando] = useState(true)
  // Sem a lista lida, a tela não sabe se há caixa aberto nem quem deve: as frases de vazio diriam
  // que ninguém deve. O fiado não é guardado no aparelho, e sem rede a leitura não chega.
  const [lida, setLida] = useState(false)
  const [semConexao, setSemConexao] = useState(false)
  const formularioRef = useRef<HTMLFormElement>(null)

  const carregar = useCallback(async () => {
    const [aberta, lista] = await Promise.all([caixa.abertaDoOperadorAtual(), fiado.dividas()])
    setSessao(aberta)
    setDividas(lista)
    setSelecionada((anterior) => lista.find((d) => d.vendaId === anterior?.vendaId))
  }, [])

  useEffect(() => {
    let vivo = true
    Promise.all([caixa.abertaDoOperadorAtual(), fiado.dividas()]).then(([aberta, lista]) => {
      if (vivo) { setSessao(aberta); setDividas(lista); setLida(true) }
    }).catch((falha) => {
      if (!vivo) return
      // A frase do erro sem resposta fala de escrita a conferir; aqui só a leitura não chegou.
      if (falha instanceof SemConexao) setSemConexao(true)
      else setErro({ texto: erroDeCadastro(falha), lugar: 'tela' })
    }).finally(() => { if (vivo) setCarregando(false) })
    return () => { vivo = false }
  }, [])

  // O formulário abre depois da lista inteira: sem rolar até ele, tocar Receber no primeiro devedor
  // de uma lista longa não mudaria nada à vista.
  const vendaSelecionada = selecionada?.vendaId
  useEffect(() => {
    if (!vendaSelecionada) return
    formularioRef.current?.scrollIntoView?.({ block: 'start' })
    formularioRef.current?.querySelector('input')?.focus()
  }, [vendaSelecionada])

  async function receber(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault()
    if (!selecionada || !sessao) return
    // O zero e o valor acima do saldo o servidor também recusa; a tela diz antes, perto do botão.
    const quantia = lerDinheiro(valor)
    if (quantia === null) {
      setErro({ lugar: 'recebimento', texto: 'Informe o valor recebido com até duas casas decimais.' })
      return
    }
    if (quantia <= 0) {
      setErro({ lugar: 'recebimento', texto: 'Informe um valor recebido maior que zero.' })
      return
    }
    if (quantia > selecionada.saldoDevedor) {
      setErro({ lugar: 'recebimento', texto: 'O valor recebido passa do saldo desta venda.' })
      return
    }
    setOcupado(true); setErro(undefined)
    try {
      // O NSU só vai no cartão, e já sem os espaços das pontas, como o servidor compara o reenvio.
      const nsuDoRecebimento = forma === 'CARTAO' ? nsu : undefined
      const intencao = await intencaoOnline(`/api/vendas/${selecionada.vendaId}/recebimentos`,
        { valor: quantia, forma, nsu: normalizarNsu(nsuDoRecebimento) }, identidade)
      const registrado = await vendas.receber(selecionada.vendaId, quantia, forma, intencao.id,
        nsuDoRecebimento)
      setComprovante(await vendas.comprovanteDeRecebimento(selecionada.vendaId, registrado.id))
      await carregar()
      intencao.confirmar()
      setValor(''); setNsu('')
    } catch (falha) {
      setErro({ lugar: 'recebimento', texto: falha instanceof SemConexao
        ? 'Sem conexão. Tente registrar o mesmo recebimento quando a rede voltar.'
        : erroDeCadastro(falha) })
    }
    finally { setOcupado(false) }
  }

  async function compartilhar() {
    if (!comprovante || !identidade || !navigator.share) return
    try {
      await navigator.share({ title: 'Comprovante de recebimento não fiscal',
        text: textoDoComprovante(comprovante, identidade.nomeNegocio) })
    } catch (falha) {
      if ((falha as Error).name !== 'AbortError') setErro({ texto: erroDeCadastro(falha), lugar: 'comprovante' })
    }
  }

  /**
   * Entrega a mensagem ao compartilhamento do aparelho, de onde o dono a manda pelo WhatsApp ou outro
   * aplicativo. Sem compartilhamento, ou quando ele falha sem ter sido cancelado, a mensagem vai para a
   * área de transferência, e a tela só diz que copiou depois da cópia feita.
   */
  async function cobrar(devedor: Devedor) {
    if (!identidade) return
    const texto = mensagemDeCobranca({ nomeCliente: devedor.nomeCliente, nomeNegocio: identidade.nomeNegocio,
      dividas: devedor.dividas, chavePix: identidade.chavePix, cidadePix: identidade.cidadePix })
    setCobranca(undefined); setCobrando(true)
    try {
      if (typeof navigator.share === 'function') {
        try {
          await navigator.share({ text: texto })
          return
        } catch (falha) {
          // Quem fecha o compartilhamento sem escolher desistiu, e não precisa de aviso nem de cópia.
          if ((falha as Error).name === 'AbortError') return
        }
      }
      try {
        await navigator.clipboard.writeText(texto)
        setCobranca({ clienteId: devedor.clienteId, copiada: true })
      } catch {
        setCobranca({ clienteId: devedor.clienteId, copiada: false, texto })
      }
    } finally {
      setCobrando(false)
    }
  }

  const erroEm = (lugar: LugarDoErro) => erro?.lugar === lugar ? erro.texto : undefined
  const devedores = agruparPorCliente(dividas)
  const encontrados = filtrarPorNome(devedores, busca, (devedor) => devedor.nomeCliente)
  // O total é da Conta inteira, e não muda com a busca.
  const totalCentavos = devedores.reduce((soma, devedor) => soma + devedor.totalCentavos, 0)

  // Com a Conta só leitura, o recebimento seria recusado: ele põe dinheiro no caixa.
  const contaSoLeitura = somenteLeitura(identidade, hojeNoBalcao())
  // Cobrar fala em nome do negócio com quem deve, que é decisão do dono, como vender fiado. No só
  // leitura, a cobrança seria o começo de um recebimento que a Conta não pode registrar.
  const podeCobrar = identidade?.perfil === 'ADMIN' && !contaSoLeitura
  const semChavePix = !identidade?.chavePix || !identidade.cidadePix

  // O recebimento continua sendo de uma venda por vez, como a dívida é de cada venda.
  function receberDe(divida: Divida) {
    return sessao && !contaSoLeitura && <button type="button" className="botao botao--secundario"
      onClick={() => { setSelecionada(divida); setComprovante(undefined); setValor(''); setNsu(''); setErro(undefined) }}>
      Receber</button>
  }

  /** A resposta do Cobrar no cartão de quem foi cobrado, embaixo dos botões. */
  function respostaDaCobranca(devedor: Devedor) {
    if (cobranca?.clienteId !== devedor.clienteId) return null
    if (cobranca.copiada) {
      return <Mensagem tipo="info"
        texto={`Mensagem para ${devedor.nomeCliente} copiada. Cole no WhatsApp ou em outro aplicativo.`} />
    }
    return <div className="fiado__cobranca">
      <Mensagem tipo="erro" texto="Não foi possível copiar. Selecione o texto abaixo e copie à mão." />
      <textarea className="campo__entrada" readOnly rows={8} value={cobranca.texto}
        aria-label={`Mensagem de cobrança para ${devedor.nomeCliente}`} />
    </div>
  }

  return <section className="cadastro">
    <div className="cadastro__topo"><div><TituloComAjuda titulo="Fiado" ajuda={AJUDA.fiado} />
      <p>Quem deve, com o saldo de cada venda. Cada recebimento entra no caixa de quem o registra.</p>
    </div></div>
    <Mensagem tipo="erro" texto={erroEm('tela')} />
    <Mensagem tipo="info" texto={semConexao ? 'Sem conexão. O fiado precisa de rede para mostrar quem deve '
      + 'e registrar recebimentos. Quando a rede voltar, abra o Fiado de novo.' : undefined} />
    {!carregando && devedores.length > 0 && <p className="fiado__total">Total em aberto:{' '}
      <strong>{moeda.format(totalCentavos / 100)}</strong>, de {devedores.length === 1 ? '1 cliente' : `${devedores.length} clientes`}.</p>}
    {carregando ? <p>Carregando...</p> : lida && <>
      {contaSoLeitura && <p>Com a Conta só leitura, receber fiado volta depois do pagamento do plano.</p>}
      {/* Sem caixa não há recebimento: ir ao caixa é a ação da tela, e vem como botão. */}
      {!sessao && !contaSoLeitura && <>
        <p>Abra o seu caixa para registrar recebimentos.</p>
        <p><Link className="botao" to="/caixa">Ir ao caixa</Link></p>
      </>}
      {dividas.length === 0 ? <p>Nenhuma venda com saldo devedor.</p> : <>
        {/* Sem a chave, a mensagem sai sem o Pix, e nada no compartilhamento diz que ele faltou. */}
        {podeCobrar && semChavePix && <p>Cadastre a chave Pix em <Link to="/configuracao">Configuração</Link>
          {' '}para a cobrança levar o Pix do total.</p>}
        <label className="cadastro__busca">Buscar pelo nome do cliente
          <input type="search" value={busca} onChange={(evento) => setBusca(evento.target.value)} />
        </label>
        {encontrados.length === 0 && <p role="status">Nenhum cliente com saldo encontrado para {busca.trim()}.</p>}
        <ul className="cadastro__lista">{encontrados.map((devedor) => {
          // Com uma venda só, o Receber fica na própria linha, sem um toque a mais para abrir a lista.
          const unica = devedor.dividas.length === 1 ? devedor.dividas[0] : undefined
          const aberto = devedorAberto === devedor.clienteId
          const idDasVendas = `fiado-vendas-${devedor.clienteId}`
          const receber = unica && receberDe(unica)
          return <li className="cadastro__item" key={devedor.clienteId}>
            <div className="cadastro__dados"><strong>{devedor.nomeCliente}</strong>
              <p>Saldo: {moeda.format(devedor.totalCentavos / 100)}
                {unica ? '' : ` em ${devedor.dividas.length} vendas, a mais antiga ${emAberto(devedor.dividas[0].concluidoEm)}.`}</p>
              {unica && <p>{linhaDaVenda(unica)}</p>}
            </div>
            {/* Os botões juntos: soltos no cartão, a quebra de linha do celular os espalharia. Receber
                vem antes, porque é a ação do balcão e de qualquer perfil. */}
            {(receber || !unica || podeCobrar) && <div className="cadastro__acoes">
              {unica ? receber : <button type="button" className="botao botao--secundario" aria-expanded={aberto}
                aria-controls={idDasVendas} onClick={() => setDevedorAberto(aberto ? null : devedor.clienteId)}>
                {aberto ? 'Esconder vendas' : 'Ver vendas'}</button>}
              {podeCobrar && <button type="button" className="botao botao--secundario" disabled={cobrando}
                onClick={() => void cobrar(devedor)}>Cobrar</button>}
            </div>}
            {!unica && <ul id={idDasVendas} className="cadastro__lista" hidden={!aberto}>
              {devedor.dividas.map((divida) => <li className="cadastro__item" key={divida.vendaId}>
                <div><p>{linhaDaVenda(divida)}</p>
                  <p>Saldo: {moeda.format(divida.saldoDevedor)}</p></div>
                {receberDe(divida)}
              </li>)}
            </ul>}
            {respostaDaCobranca(devedor)}
          </li>
        })}</ul>
      </>}
    </>}
    {selecionada && sessao && !contaSoLeitura && <form ref={formularioRef} className="cadastro__formulario" onSubmit={(evento) => void receber(evento)}>
      <h3>Receber de {selecionada.nomeCliente}</h3>
      <p>Saldo desta venda: {moeda.format(selecionada.saldoDevedor)}</p>
      <CampoDeDinheiro rotulo="Valor recebido" required valor={valor} aoMudar={setValor} />
      <label>Forma
        <select value={forma} onChange={(evento) => setForma(evento.target.value as FormaPagamento)}>
          <option value="DINHEIRO">Dinheiro</option><option value="PIX">Pix manual</option>
          <option value="CARTAO">Cartão manual</option>
        </select></label>
      {forma === 'PIX' && <PixManual identidade={identidade} valor={valor ? lerDinheiro(valor) : null} />}
      {forma === 'CARTAO' && <label>
        {identidade?.nsuObrigatorio ? 'NSU do comprovante' : 'NSU do comprovante (opcional)'}
        <input value={nsu} autoComplete="off" required={identidade?.nsuObrigatorio === true}
          onChange={(evento) => setNsu(evento.target.value)} /></label>}
      <Mensagem tipo="erro" texto={erroEm('recebimento')} />
      <div className="cadastro__acoes"><button className="botao" disabled={ocupado}>
        {ocupado ? 'Registrando...' : 'Registrar recebimento'}</button>
        <button type="button" className="botao botao--secundario"
          onClick={() => setSelecionada(undefined)}>Cancelar</button></div>
    </form>}
    {comprovante && identidade && <section className="comprovante" aria-label="Comprovante de recebimento não fiscal">
      <h3>{identidade.nomeNegocio}</h3>
      <p><strong>Comprovante de recebimento não fiscal</strong></p>
      <p>Cliente: {comprovante.nomeCliente}</p>
      <p>Recebido em: {dataHora.format(new Date(comprovante.recebidoEm))}</p>
      <p>Forma: {ROTULO_DA_FORMA[comprovante.forma]}</p>
      <p>Valor recebido: {moeda.format(comprovante.valor)}</p>
      <p>Saldo da venda após recebimento: {moeda.format(comprovante.saldoApos)}</p>
      <p>Venda: {comprovante.vendaId}</p><p>Recebimento: {comprovante.recebimentoId}</p>
      <div className="comprovante__acoes">
        <button className="botao" type="button" onClick={() => window.print()}>Imprimir</button>
        {typeof navigator.share === 'function' && <button className="botao botao--secundario"
          type="button" onClick={() => void compartilhar()}>Compartilhar</button>}
      </div>
    </section>}
    {/* Fora do papel branco do comprovante, onde o texto claro da mensagem não se leria. */}
    <Mensagem tipo="erro" texto={erroEm('comprovante')} />
  </section>
}
