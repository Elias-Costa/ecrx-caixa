/*
 * As regras da raiz Venda do servidor, conferidas no dispositivo antes de cada gesto ir para a fila.
 *
 * Sem rede ninguém mais confere a Venda: o gesto gravado é o que o servidor vai receber, e ele
 * recusaria na sincronização o que a raiz dele não aceita. Por isso cada operação daqui aplica a
 * mesma regra da raiz e devolve a Venda nova sem tocar na anterior, e uma recusa não deixa rastro.
 * As guardas que dependem de quem opera, do caixa e do cadastro ficam em vendaLocal, do mesmo modo
 * que no servidor ficam no caso de uso.
 *
 * O dinheiro é contado em centavos inteiros e a quantidade em milésimos, e o valor de cada item é
 * arredondado no próprio item, como o servidor faz, para que o total do comprovante local feche com
 * o que o servidor vai calcular.
 */
import type { FormaPagamento, ValorDaForma } from '../api/vendas'
import { centavos, MAIOR_VALOR_EM_CENTAVOS, reais } from './dinheiro'
import { gestoAplicavel, ordenarPorDependencia, type GestoNaFila } from './fila'

/**
 * A cobrança do Pix integrado não entra na fila: ela depende da confirmação do provedor, com o
 * cliente presente. O Pix lançado à mão entra, como o cartão.
 */
export const PIX_INTEGRADO_SEM_REDE =
  'O Pix integrado precisa de rede, porque depende da confirmação do provedor. Sem rede, lance o Pix'
  + ' manual depois de ver o dinheiro no aplicativo do banco.'

export type ItemNoDispositivo = Readonly<{
  id: string
  produtoId: string
  nome: string
  unidade: string | null
  milesimos: number
  precoCentavos: number
  descontoCentavos: number
}>

export type ParcelaNoDispositivo = Readonly<{
  id: string
  forma: FormaPagamento
  valorCentavos: number
  status: 'CONFIRMADO' | 'PENDENTE'
  trocoCentavos: number
  nsu: string | null
}>

export type VendaNoDispositivo = Readonly<{
  id: string
  sessaoCaixaId: string
  usuarioId: string
  clienteId: string | null
  status: 'ABERTA' | 'CONCLUIDA'
  criadoEm: string
  concluidoEm: string | null
  descontoCentavos: number
  itens: readonly ItemNoDispositivo[]
  parcelas: readonly ParcelaNoDispositivo[]
  /** Zero no início e mais um a cada gesto aceito: é a versão que o gesto seguinte leu. */
  versao: number
}>

/** O que cada gesto grava na fila, em reais, como a API recebe. */
export type DadosDoInicio = { sessaoCaixaId: string; criadoEm: string }
export type DadosDoItem = {
  itemId: string
  produtoId: string
  nome: string
  /**
   * A unidade vista na busca, como o nome, só para a tela do aparelho. Falta nos gestos gravados
   * antes de o aparelho guardá-la, e o item aparece só com o número.
   */
  unidade?: string | null
  quantidade: number
  precoUnitario: number
  desconto: number
  versaoProduto: number | null
}
export type DadosDaRemocao = { itemId: string }
export type DadosDoDesconto = { valor: number }
export type DadosDoVinculo = { clienteId: string }
export type DadosDaParcela = {
  pagamentoId: string
  forma: FormaPagamento
  valor: number
  valorRecebido: number | null
  /** Falta nos gestos gravados antes de o aparelho conhecer o NSU, e vale como não informado. */
  nsu?: string | null
}
export type DadosDaConclusao = { concluidoEm: string }

/** O mesmo limite da coluna do NSU no servidor. */
export const TAMANHO_MAXIMO_DO_NSU = 40

/**
 * O NSU do comprovante da maquininha como o servidor o grava: sem os espaços das pontas, e nulo
 * quando o campo ficou em branco. A comparação do reenvio e o gesto usam o mesmo texto que o
 * servidor vai guardar.
 */
export function normalizarNsu(nsu: string | null | undefined): string | null {
  const cortado = (nsu ?? '').trim()
  if (cortado === '') return null
  if (cortado.length > TAMANHO_MAXIMO_DO_NSU) {
    throw new Error(`O NSU tem ${cortado.length} caracteres; o limite é ${TAMANHO_MAXIMO_DO_NSU}.`)
  }
  return cortado
}

/** O maior valor de numeric(12,3), a coluna da quantidade, em milésimos. */
const MAIOR_QUANTIDADE_EM_MILESIMOS = 999_999_999_999

const moeda = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' })

function emReais(valorEmCentavos: number): string {
  return moeda.format(valorEmCentavos / 100)
}

/**
 * A recusa da quantidade do item, com o texto e a ordem do servidor (sinal, casas, tamanho), ou nada quando ela vale.
 * A tela Vender confere com ela antes de mandar, e a regra sem rede é a mesma. O que nem é número fica com a frase do
 * zero: o campo numérico do navegador entrega vazio quando não entende o que se digitou.
 */
export function recusaDaQuantidade(quantidade: number): string | undefined {
  if (Number.isNaN(quantidade) || quantidade <= 0) return 'Informe uma quantidade maior que zero.'
  if (Number.isFinite(quantidade) && Math.abs(Math.round(quantidade * 1000) / 1000 - quantidade) > 1e-9) {
    return 'Informe uma quantidade com até três casas decimais.'
  }
  if (Math.round(quantidade * 1000) > MAIOR_QUANTIDADE_EM_MILESIMOS) return 'Informe uma quantidade menor que um bilhão.'
  return undefined
}

function milesimos(quantidade: number): number {
  const recusa = recusaDaQuantidade(quantidade)
  if (recusa) throw new Error(recusa)
  return Math.round(quantidade * 1000)
}

/**
 * Quantidade vezes preço, arredondado para centavos no próprio item com HALF_UP, como o servidor
 * faz. Milésimos vezes centavos dá milésimos de centavo, e esse produto pode passar do maior
 * inteiro exato do JavaScript; por isso a conta é feita em BigInt.
 */
export function valorBruto(item: ItemNoDispositivo): number {
  return valorBrutoEmCentavos(item.milesimos, item.precoCentavos)
}

/** A mesma conta do item, para quem mostra um valor antes de o item existir, como a conferência do pedido. */
export function valorBrutoEmCentavos(milesimosDaQuantidade: number, precoCentavos: number): number {
  const milesimosDeCentavo = BigInt(milesimosDaQuantidade) * BigInt(precoCentavos)
  return Number((milesimosDeCentavo + 500n) / 1000n)
}

export function subtotal(item: ItemNoDispositivo): number {
  return valorBruto(item) - item.descontoCentavos
}

export function somaDosItens(venda: VendaNoDispositivo): number {
  return venda.itens.reduce((soma, item) => soma + subtotal(item), 0)
}

export function total(venda: VendaNoDispositivo): number {
  return somaDosItens(venda) - venda.descontoCentavos
}

/**
 * O que as parcelas já cobrem. Sem rede toda parcela conta para a conclusão: dinheiro, cartão e Pix
 * lançado à mão nascem confirmados e o FIADO pendente cobre a parte dele (RF33). A cobrança do Pix
 * integrado, a única que espera um provedor, não entra na fila.
 */
export function lancado(venda: VendaNoDispositivo): number {
  return venda.parcelas.reduce((soma, parcela) => soma + parcela.valorCentavos, 0)
}

export function faltaPagar(venda: VendaNoDispositivo): number {
  return total(venda) - lancado(venda)
}

/** O que a conclusão põe na gaveta: só o dinheiro em espécie confirmado, como no servidor. */
export function dinheiroNaGaveta(venda: VendaNoDispositivo): number {
  return venda.parcelas
    .filter((parcela) => parcela.forma === 'DINHEIRO' && parcela.status === 'CONFIRMADO')
    .reduce((soma, parcela) => soma + parcela.valorCentavos, 0)
}

/** A ordem em que o servidor declara as formas, a mesma das linhas da lista que ele devolve. */
const ORDEM_DAS_FORMAS: FormaPagamento[] = ['DINHEIRO', 'PIX', 'CARTAO', 'FIADO']

/**
 * Quanto entrou por forma, pela regra do servidor na lista do caixa: a parcela confirmada e a do
 * fiado, que fica pendente até o cliente pagar, somadas em centavos. Vale para a Venda feita aqui e
 * para a do servidor guardada para ler sem rede; o Pix aguardando confirmação fica de fora.
 */
export function formasDasParcelas(parcelas: readonly { forma: FormaPagamento; status: string; centavos: number }[]): ValorDaForma[] {
  const porForma = new Map<FormaPagamento, number>()
  for (const parcela of parcelas) {
    if (parcela.status !== 'CONFIRMADO' && parcela.forma !== 'FIADO') continue
    porForma.set(parcela.forma, (porForma.get(parcela.forma) ?? 0) + parcela.centavos)
  }
  return ORDEM_DAS_FORMAS.filter((forma) => porForma.has(forma))
    .map((forma) => ({ forma, valor: reais(porForma.get(forma) ?? 0) }))
}

/** Como cada forma sem troco aparece na recusa do valor recebido. */
const ROTULO_SEM_TROCO: Record<Exclude<FormaPagamento, 'DINHEIRO'>, string> = {
  PIX: 'Pix',
  CARTAO: 'Cartão',
  FIADO: 'Fiado',
}

function avancar(venda: VendaNoDispositivo, mudancas: Partial<VendaNoDispositivo>): VendaNoDispositivo {
  return { ...venda, ...mudancas, versao: venda.versao + 1 }
}

/** A situação como a tela a diz, para a recusa não mostrar o valor da API. */
const SITUACAO: Record<VendaNoDispositivo['status'], string> = {
  ABERTA: 'aberta', CONCLUIDA: 'concluída',
}

function exigirAberta(venda: VendaNoDispositivo): void {
  if (venda.status !== 'ABERTA') {
    throw new Error(`Esta venda já está ${SITUACAO[venda.status]} e não aceita mais alteração.`)
  }
}

/** Parcela lançada não se desfaz, então nenhuma montagem pode deixar o total abaixo dela. */
function exigirTotalNaoAbaixoDoLancado(venda: VendaNoDispositivo, totalResultante: number,
  operacao: string): void {
  const jaLancado = lancado(venda)
  if (totalResultante < jaLancado) {
    throw new Error(`${operacao} deixaria o total da venda em ${emReais(totalResultante)}, abaixo dos `
      + `${emReais(jaLancado)} já lançados em pagamento. Parcela lançada não se desfaz.`)
  }
}

export function abrirVenda(dados: DadosDoInicio & { id: string; usuarioId: string }): VendaNoDispositivo {
  return {
    id: dados.id, sessaoCaixaId: dados.sessaoCaixaId, usuarioId: dados.usuarioId, clienteId: null,
    status: 'ABERTA', criadoEm: dados.criadoEm, concluidoEm: null, descontoCentavos: 0,
    itens: [], parcelas: [], versao: 0,
  }
}

/** A unidade do produto vendido por peça, cuja quantidade não tem fração. */
export const UNIDADE_INTEIRA = 'un'

/**
 * A mesma regra do servidor: o produto vendido por "un", ou sem unidade, só aceita quantidade
 * inteira. A unidade é texto livre, e qualquer outra grafia, como "unid" ou "kg", continua com três
 * casas; maiúscula e espaço nas pontas não contam. Quantidade que nem é número, zero ou negativa fica para a
 * recusa da quantidade: -1,5 bala é quantidade que não vale, não fração.
 */
export function exigirInteiraNaUnidade(nome: string, unidade: string | null | undefined,
  quantidade: number): void {
  const aparada = (unidade ?? '').trim().toLowerCase()
  const vendidoPorPeca = aparada === '' || aparada === UNIDADE_INTEIRA
  if (vendidoPorPeca && Number.isFinite(quantidade) && quantidade > 0 && !Number.isInteger(quantidade)) {
    throw new Error(`O produto ${nome} é vendido por unidade e só aceita quantidade inteira.`)
  }
}

/** Lança o item novo da comanda, com a regra da unidade que o produto tem na busca. */
export function adicionarItem(venda: VendaNoDispositivo, dados: DadosDoItem): VendaNoDispositivo {
  exigirAberta(venda)
  exigirInteiraNaUnidade(dados.nome, dados.unidade, dados.quantidade)
  return lancarItem(venda, dados)
}

/**
 * O lançamento sem a regra da unidade, para reaplicar o gesto que já está na fila. Um gesto gravado
 * antes da regra, com fração num produto vendido por unidade, derrubaria a projeção inteira do PDV e
 * do caixa; quem o recusa é o servidor, e o gesto recusado sai da projeção pela revisão.
 */
function lancarItem(venda: VendaNoDispositivo, dados: DadosDoItem): VendaNoDispositivo {
  exigirAberta(venda)
  const item: ItemNoDispositivo = {
    id: dados.itemId,
    produtoId: dados.produtoId,
    nome: dados.nome,
    unidade: dados.unidade ?? null,
    milesimos: milesimos(dados.quantidade),
    precoCentavos: centavos(dados.precoUnitario, 'Preço unitário'),
    descontoCentavos: centavos(dados.desconto, 'Desconto do item'),
  }
  const bruto = valorBruto(item)
  if (!Number.isSafeInteger(bruto) || bruto > MAIOR_VALOR_EM_CENTAVOS) {
    throw new Error('O valor do item passa do maior valor que o sistema guarda.')
  }
  if (item.descontoCentavos > bruto) {
    // Igual ao bruto passa: o item vira cortesia e vale zero.
    throw new Error(`O desconto de ${emReais(item.descontoCentavos)} é maior que o valor do item, `
      + `${emReais(bruto)}. Brinde é preço zero, não desconto acima do valor.`)
  }
  return avancar(venda, { itens: [...venda.itens, item] })
}

export function removerItem(venda: VendaNoDispositivo, itemId: string): VendaNoDispositivo {
  exigirAberta(venda)
  const item = venda.itens.find((candidato) => candidato.id === itemId)
  if (!item) throw new Error('Este item não está na venda.')
  const somaSemOItem = somaDosItens(venda) - subtotal(item)
  const totalSemOItem = somaSemOItem - venda.descontoCentavos
  if (totalSemOItem < 0) {
    throw new Error(`Remover o item deixaria o desconto da venda, ${emReais(venda.descontoCentavos)}, `
      + `maior que a soma dos itens restantes, ${emReais(somaSemOItem)}. Reduza o desconto antes de `
      + 'remover o item.')
  }
  exigirTotalNaoAbaixoDoLancado(venda, totalSemOItem, 'Remover o item')
  return avancar(venda, { itens: venda.itens.filter((candidato) => candidato.id !== itemId) })
}

/** Substitui o desconto anterior, não acumula; zero o tira. */
export function aplicarDesconto(venda: VendaNoDispositivo, valor: number): VendaNoDispositivo {
  exigirAberta(venda)
  const desconto = centavos(valor, 'Desconto da venda')
  const soma = somaDosItens(venda)
  if (desconto > soma) {
    throw new Error(`O desconto de ${emReais(desconto)} é maior que a soma dos itens, ${emReais(soma)}. `
      + 'O total da venda não fica negativo.')
  }
  exigirTotalNaoAbaixoDoLancado(venda, soma - desconto, 'Aplicar o desconto')
  return avancar(venda, { descontoCentavos: desconto })
}

export function vincularCliente(venda: VendaNoDispositivo, clienteId: string): VendaNoDispositivo {
  exigirAberta(venda)
  if (!clienteId) throw new Error('Informe o Cliente.')
  return avancar(venda, { clienteId })
}

/**
 * Com a parcela FIADO lançada o Cliente não sai: parcela lançada não se desfaz, e a conclusão com
 * FIADO exige Cliente, então a Venda ficaria sem como concluir. Trocar por outro continua valendo.
 */
export function desvincularCliente(venda: VendaNoDispositivo): VendaNoDispositivo {
  exigirAberta(venda)
  if (venda.parcelas.some((parcela) => parcela.forma === 'FIADO')) {
    throw new Error('A venda tem pagamento no fiado e precisa de cliente; troque o cliente em vez de tirá-lo.')
  }
  return avancar(venda, { clienteId: null })
}

/**
 * Lança uma parcela. Não conclui a Venda, mesmo quando fecha a conta: quem conclui é concluir.
 * O troco sai do que o cliente entregou menos o valor da parcela, e só o dinheiro devolve troco.
 *
 * O NSU só existe no cartão. Se a Conta o exige, quem confere é vendaLocal, antes de gravar o
 * gesto, e não esta função: ela também remonta os gestos já gravados, inclusive os de antes de a
 * exigência ligar, e nenhum deles pode deixar de valer depois.
 */
export function registrarPagamento(venda: VendaNoDispositivo, dados: DadosDaParcela): VendaNoDispositivo {
  exigirAberta(venda)
  const forma = dados.forma
  const valor = centavos(dados.valor, 'Valor da parcela')
  if (valor === 0) throw new Error('O valor da parcela tem de ser positivo.')
  const valorRecebido = dados.valorRecebido ?? null
  const nsu = normalizarNsu(dados.nsu)
  if (nsu !== null && forma !== 'CARTAO') {
    throw new Error('O NSU só existe no pagamento em cartão.')
  }

  let trocoCentavos = 0
  if (forma === 'DINHEIRO') {
    if (valorRecebido === null) {
      throw new Error('Informe o valor recebido em dinheiro, mesmo quando o cliente paga o valor exato.')
    }
    const recebido = centavos(valorRecebido, 'Valor recebido')
    if (recebido < valor) {
      throw new Error(`O valor recebido em dinheiro, ${emReais(recebido)}, é menor que o valor da `
        + `parcela, ${emReais(valor)}.`)
    }
    trocoCentavos = recebido - valor
  } else if (valorRecebido !== null) {
    throw new Error(`${ROTULO_SEM_TROCO[forma]} não devolve troco e não aceita valor recebido em espécie.`)
  }

  const falta = faltaPagar(venda)
  if (valor > falta) {
    throw new Error(`A parcela de ${emReais(valor)} é maior que o que falta pagar, ${emReais(falta)}.`)
  }
  if (forma === 'FIADO' && venda.parcelas.some((parcela) => parcela.forma === 'FIADO')) {
    throw new Error('A venda aceita um só pagamento no fiado.')
  }
  const parcela: ParcelaNoDispositivo = {
    id: dados.pagamentoId, forma, valorCentavos: valor,
    status: forma === 'FIADO' ? 'PENDENTE' : 'CONFIRMADO', trocoCentavos, nsu,
  }
  return avancar(venda, { parcelas: [...venda.parcelas, parcela] })
}

export function concluir(venda: VendaNoDispositivo, concluidoEm: string): VendaNoDispositivo {
  if (venda.status !== 'ABERTA') throw new Error(`Esta venda já está ${SITUACAO[venda.status]} e não conclui de novo.`)
  if (venda.itens.length === 0) {
    throw new Error('A Venda não tem item e não conclui: venda de nada não é venda.')
  }
  if (venda.parcelas.some((parcela) => parcela.forma === 'FIADO') && !venda.clienteId) {
    throw new Error('Vincule o cliente antes de concluir a venda no fiado.')
  }
  const falta = faltaPagar(venda)
  if (falta !== 0) {
    throw new Error(`A Venda tem ${emReais(lancado(venda))} em parcelas para um total de `
      + `${emReais(total(venda))}; faltam ${emReais(falta)}.`)
  }
  return avancar(venda, { status: 'CONCLUIDA', concluidoEm })
}

/**
 * Remonta as Vendas do dispositivo a partir dos gestos, reaplicando as mesmas operações que os
 * conferiram antes de gravar, na ordem das dependências. O gesto recusado na revisão não entra.
 * O usuário vem de quem está autenticado, porque a fila já é dele e o gesto não o repete.
 */
export function projetarVendas(gestos: readonly GestoNaFila[], usuarioId: string): Map<string, VendaNoDispositivo> {
  const vendas = new Map<string, VendaNoDispositivo>()
  const daVenda = ordenarPorDependencia(gestos.filter((gesto) =>
    gesto.tipo.startsWith('venda.') && gestoAplicavel(gesto)))
  for (const gesto of daVenda) {
    if (gesto.tipo === 'venda.iniciar') {
      vendas.set(gesto.registroId, vendaDoInicio(gesto, usuarioId))
      continue
    }
    const atual = vendas.get(gesto.registroId)
    if (atual) vendas.set(gesto.registroId, aplicarGesto(atual, gesto))
  }
  return vendas
}

/**
 * As Vendas como o balcão as registrou, com o gesto recusado junto, para dizer qual venda foi recusada
 * pela hora e pelo valor que a pessoa viu. Só serve para mostrar: o que vale para a gaveta e para o
 * servidor é {@link projetarVendas}. O gesto feito depois de um recusado foi conferido sem ele, e por
 * isso pode não caber aqui, como a conclusão que pagou o total sem o item recusado: esse fica de fora.
 */
export function remontarComoRegistrada(gestos: readonly GestoNaFila[], usuarioId: string): Map<string, VendaNoDispositivo> {
  const vendas = new Map<string, VendaNoDispositivo>()
  for (const gesto of ordenarPorDependencia(gestos.filter((gesto) => gesto.tipo.startsWith('venda.')))) {
    if (gesto.tipo === 'venda.iniciar') {
      vendas.set(gesto.registroId, vendaDoInicio(gesto, usuarioId))
      continue
    }
    const atual = vendas.get(gesto.registroId)
    if (!atual) continue
    try {
      vendas.set(gesto.registroId, aplicarGesto(atual, gesto))
    } catch {
      // A venda fica como estava antes deste gesto.
    }
  }
  return vendas
}

function vendaDoInicio(gesto: GestoNaFila, usuarioId: string): VendaNoDispositivo {
  const dados = gesto.payload as DadosDoInicio
  return abrirVenda({
    id: gesto.registroId, usuarioId, sessaoCaixaId: dados.sessaoCaixaId, criadoEm: dados.criadoEm,
  })
}

function aplicarGesto(venda: VendaNoDispositivo, gesto: GestoNaFila): VendaNoDispositivo {
  switch (gesto.tipo) {
    case 'venda.adicionarItem': return lancarItem(venda, gesto.payload as DadosDoItem)
    case 'venda.removerItem': return removerItem(venda, (gesto.payload as DadosDaRemocao).itemId)
    case 'venda.aplicarDesconto': return aplicarDesconto(venda, (gesto.payload as DadosDoDesconto).valor)
    case 'venda.vincularCliente': return vincularCliente(venda, (gesto.payload as DadosDoVinculo).clienteId)
    case 'venda.desvincularCliente': return desvincularCliente(venda)
    case 'venda.registrarPagamento': return registrarPagamento(venda, gesto.payload as DadosDaParcela)
    case 'venda.concluir': return concluir(venda, (gesto.payload as DadosDaConclusao).concluidoEm)
    default: throw new Error(`Gesto de Venda desconhecido: ${gesto.tipo}`)
  }
}
