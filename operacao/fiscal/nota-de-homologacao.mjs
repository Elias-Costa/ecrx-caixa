// Manda uma NFC-e de teste à Focus NFe, no ambiente de homologação, sem passar pela aplicação. Serve para
// saber, com o certificado de um negócio de verdade, se o provedor autoriza a nota com os dados que há e
// se aceita, pela API, a venda feita sem rede com a hora do balcão.
//
// Uso:
//   node operacao/fiscal/nota-de-homologacao.mjs conferir <nota.json>
//   node operacao/fiscal/nota-de-homologacao.mjs emitir <nota.json> [minutos de atraso]
//   node operacao/fiscal/nota-de-homologacao.mjs contingencia <nota.json> <minutos de atraso> <serie> <numero>
//   node operacao/fiscal/nota-de-homologacao.mjs consultar <referencia>
//
// O conferir não usa a rede nem o token. Os outros leem o token de homologação do emitente em
// ECRX_CAIXA_FOCUS_TOKEN. A resposta inteira da Focus sai na saída padrão, em JSON, e o resto, na de erro.
// O comando termina com 0 só quando a Focus responde autorizado.
//
// O arquivo da nota é o corpo do pedido na forma da própria Focus, sem a data, que é preenchida aqui. Um
// campo que este script não conhece segue como veio, então dá para testar um grupo novo do imposto só
// mudando o arquivo.
//
// O endereço é fixo, e não uma opção, para nenhum engano emitir uma nota com valor fiscal.
//
// Sem dependência: só o Node. O teste ao lado confere o pedido montado sem usar a rede.
import { randomInt, randomUUID } from 'node:crypto'
import { readFile } from 'node:fs/promises'
import { pathToFileURL } from 'node:url'

const HOMOLOGACAO = 'https://homologacao.focusnfe.com.br'
const ESPERA_EM_MS = 60_000
const MINUTO_EM_MS = 60_000
const TRES_HORAS_EM_MS = 180 * MINUTO_EM_MS
// Da 890 em diante, a SEFAZ reserva as séries a quem emite pelo site dela.
const MAIOR_SERIE = 889

// A SEFAZ rejeita, em homologação, a nota cujo primeiro item tenha outra descrição.
export const DESCRICAO_DE_HOMOLOGACAO =
  'NOTA FISCAL EMITIDA EM AMBIENTE DE HOMOLOGACAO - SEM VALOR FISCAL'

const DA_NOTA = ['cnpj_emitente', 'natureza_operacao', 'presenca_comprador', 'modalidade_frete',
  'local_destino']
const DO_ITEM = ['numero_item', 'codigo_produto', 'descricao', 'codigo_ncm', 'cfop',
  'unidade_comercial', 'unidade_tributavel', 'icms_origem', 'icms_situacao_tributaria',
  'pis_situacao_tributaria', 'cofins_situacao_tributaria']
const VALORES_DO_ITEM = ['quantidade_comercial', 'quantidade_tributavel', 'valor_unitario_comercial',
  'valor_unitario_tributavel', 'valor_bruto']
const PREENCHIDOS_AQUI = ['data_emissao', 'numero', 'serie', 'codigo_unico']

/** O que falta ou não bate na nota, uma frase por problema; vazia quando ela pode ser enviada. */
export function problemasDaNota(nota) {
  if (nota === null || typeof nota !== 'object' || Array.isArray(nota)) {
    return ['o arquivo nao e um objeto JSON']
  }
  const problemas = [
    ...semTexto(nota, DA_NOTA, ''),
    ...PREENCHIDOS_AQUI.filter((campo) => campo in nota)
      .map((campo) => `${campo}: tire do arquivo, porque o script preenche`),
  ]
  if (temTexto(nota.cnpj_emitente) && !/^[0-9A-Z]{12}\d{2}$/.test(nota.cnpj_emitente)) {
    problemas.push('cnpj_emitente: sao 14 caracteres, sem pontuacao')
  }
  const itens = lista(nota.items)
  const pagamentos = lista(nota.formas_pagamento)
  if (itens.length === 0) problemas.push('items: a nota precisa de ao menos um item')
  if (pagamentos.length === 0) problemas.push('formas_pagamento: a nota precisa de ao menos uma')
  if (itens.length > 0 && itens[0].descricao !== DESCRICAO_DE_HOMOLOGACAO) {
    problemas.push(`items[0].descricao: em homologacao precisa ser ${DESCRICAO_DE_HOMOLOGACAO}`)
  }
  itens.forEach((item, i) => {
    problemas.push(...semTexto(item, DO_ITEM, `items[${i}].`))
    problemas.push(...semNumero(item, VALORES_DO_ITEM, `items[${i}].`))
    // Um centavo de folga: o unitário tem mais casas que o valor do item, e o arredondamento é de quem
    // montou o arquivo.
    const calculado = item.quantidade_comercial * item.valor_unitario_comercial
    if (Math.abs(centavos(calculado) - centavos(item.valor_bruto)) > 1) {
      problemas.push(`items[${i}].valor_bruto: nao e a quantidade vezes o valor unitario`)
    }
  })
  pagamentos.forEach((pagamento, i) => {
    problemas.push(...semTexto(pagamento, ['forma_pagamento'], `formas_pagamento[${i}].`))
    problemas.push(...semNumero(pagamento, ['valor_pagamento'], `formas_pagamento[${i}].`))
  })
  if (problemas.length === 0) {
    const total = soma(itens, (item) => centavos(item.valor_bruto) - centavos(item.valor_desconto ?? 0))
    const pago = soma(pagamentos, (pagamento) => centavos(pagamento.valor_pagamento))
      - centavos(nota.valor_troco ?? 0)
    if (total !== pago) {
      problemas.push(`formas_pagamento: somam ${reais(pago)}, sem o troco, e os itens, ${reais(total)}`)
    }
  }
  return problemas
}

/** O pedido de emissão, com a data de agora menos o atraso; em contingência, também com a numeração. */
export function pedidoDeEmissao(nota, { atrasoEmMinutos = 0, contingencia = null, agora = new Date() } = {}) {
  const problemas = problemasDaNota(nota)
  if (problemas.length > 0) throw new Error(`a nota nao pode ser enviada:\n  ${problemas.join('\n  ')}`)

  const referencia = `homologacao-${randomUUID()}`
  const busca = new URLSearchParams({ ref: referencia, completa: '1' })
  const corpo = { ...nota, data_emissao: horaDoBalcao(agora, atrasoEmMinutos) }
  if (contingencia) {
    busca.set('forma_emissao', 'offline')
    corpo.serie = contingencia.serie
    corpo.numero = contingencia.numero
    // O código numérico da chave de acesso. Na emissão normal, quem o escolhe é a Focus.
    corpo.codigo_unico = String(randomInt(100_000_000)).padStart(8, '0')
  }
  return { referencia, metodo: 'POST', caminho: `/v2/nfce?${busca}`, corpo }
}

/** O pedido de consulta de uma nota já enviada, com o que a Focus mandou à SEFAZ. */
export function pedidoDeConsulta(referencia) {
  if (!/^homologacao-[0-9a-f-]{36}$/.test(referencia ?? '')) {
    throw new Error(`referencia invalida: ${referencia}; use a que o envio mostrou`)
  }
  return { referencia, metodo: 'GET', caminho: `/v2/nfce/${referencia}?completa=1` }
}

/** Manda o pedido e devolve o código HTTP e a resposta, em JSON ou, se não for JSON, em texto. */
export async function mandar(pedido, token, buscar = fetch) {
  if (!temTexto(token)) throw new Error('informe o token de homologacao em ECRX_CAIXA_FOCUS_TOKEN')
  const cabecalhos = { Authorization: `Basic ${Buffer.from(`${token.trim()}:`).toString('base64')}` }
  if (pedido.corpo) cabecalhos['Content-Type'] = 'application/json'
  let resposta
  let texto
  try {
    resposta = await buscar(`${HOMOLOGACAO}${pedido.caminho}`, {
      method: pedido.metodo,
      headers: cabecalhos,
      body: pedido.corpo && JSON.stringify(pedido.corpo),
      // Um redirecionamento levaria o token e os dados do negócio a outro endereço.
      redirect: 'error',
      signal: AbortSignal.timeout(ESPERA_EM_MS),
    })
    texto = await resposta.text()
  } catch (erro) {
    // A nota pode ter chegado antes de a conexão cair: só a consulta diz.
    throw new Error(`sem resposta da Focus (${erro.cause?.code ?? erro.name});`
      + ` antes de mandar de novo, consulte ${pedido.referencia}`, { cause: erro })
  }
  try {
    return { codigoHttp: resposta.status, resposta: JSON.parse(texto) }
  } catch {
    return { codigoHttp: resposta.status, resposta: texto }
  }
}

/** O resultado numa frase. A nota em contingência pode estar autorizada só pela Focus, e não pela SEFAZ. */
export function resumo({ codigoHttp, resposta }) {
  if (resposta?.status === 'autorizado') {
    if (resposta.contingencia_offline && !resposta.contingencia_offline_efetivada) {
      return 'aceita pela Focus em contingencia, ainda sem a SEFAZ: consulte a referencia de novo'
    }
    return `autorizada pela SEFAZ: ${resposta.status_sefaz} ${resposta.mensagem_sefaz}`
  }
  if (resposta?.status === 'erro_autorizacao') {
    return `rejeitada pela SEFAZ: ${resposta.status_sefaz} ${resposta.mensagem_sefaz}`
  }
  return `recusada pela Focus: HTTP ${codigoHttp} ${resposta?.mensagem ?? ''}`.trim()
}

// O instante no fuso de Brasília, com o deslocamento escrito: é ele que diz à SEFAZ de quando é a nota,
// seja qual for o fuso da máquina.
function horaDoBalcao(agora, atrasoEmMinutos) {
  const local = new Date(agora.getTime() - atrasoEmMinutos * MINUTO_EM_MS - TRES_HORAS_EM_MS)
  return `${local.toISOString().slice(0, 19)}-03:00`
}

function lista(valor) {
  return Array.isArray(valor) ? valor : []
}

function temTexto(valor) {
  return typeof valor === 'string' && valor.trim() !== ''
}

function semTexto(objeto, campos, onde) {
  return campos.filter((campo) => !temTexto(objeto[campo])).map((campo) => `${onde}${campo}: falta`)
}

function semNumero(objeto, campos, onde) {
  return campos.filter((campo) => !(typeof objeto[campo] === 'number' && objeto[campo] > 0))
    .map((campo) => `${onde}${campo}: precisa ser um numero maior que zero`)
}

function soma(valores, parcela) {
  return valores.reduce((total, valor) => total + parcela(valor), 0)
}

function centavos(valor) {
  return Math.round(valor * 100)
}

function reais(valorEmCentavos) {
  return (valorEmCentavos / 100).toFixed(2)
}

function inteiro(texto, nome, minimo, maximo = 999_999_999) {
  if (!/^\d{1,9}$/.test(texto ?? '') || Number(texto) < minimo || Number(texto) > maximo) {
    throw new Error(`${nome}: informe um numero inteiro de ${minimo} a ${maximo}`)
  }
  return Number(texto)
}

async function notaDoArquivo(caminho) {
  if (!caminho) throw new Error('informe o arquivo da nota')
  const texto = await readFile(caminho, 'utf8')
  try {
    return JSON.parse(texto)
  } catch (erro) {
    throw new Error(`${caminho} nao e um JSON valido: ${erro.message}`, { cause: erro })
  }
}

async function pedidoDoComando([comando, alvo, minutos, serie, numero]) {
  switch (comando) {
    case 'conferir':
      return pedidoDeEmissao(await notaDoArquivo(alvo))
    case 'emitir':
      return pedidoDeEmissao(await notaDoArquivo(alvo),
        { atrasoEmMinutos: inteiro(minutos ?? '0', 'minutos de atraso', 0) })
    case 'contingencia':
      return pedidoDeEmissao(await notaDoArquivo(alvo), {
        atrasoEmMinutos: inteiro(minutos, 'minutos de atraso', 0),
        contingencia: {
          serie: String(inteiro(serie, 'serie', 1, MAIOR_SERIE)),
          numero: String(inteiro(numero, 'numero', 1)),
        },
      })
    case 'consultar':
      return pedidoDeConsulta(alvo)
    default:
      throw new Error('informe conferir, emitir, contingencia ou consultar')
  }
}

// Roda como comando só quando chamado direto; o teste importa as funções sem executar nada.
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const argumentos = process.argv.slice(2)
  try {
    const pedido = await pedidoDoComando(argumentos)
    if (argumentos[0] === 'conferir') {
      console.log(JSON.stringify(pedido.corpo, null, 2))
      console.error('a nota esta na forma que a Focus pede; nada foi enviado')
    } else {
      // Antes do envio, para a referência não se perder se a resposta não vier.
      console.error(`referencia: ${pedido.referencia}`)
      if (pedido.corpo) console.error(`hora da emissao: ${pedido.corpo.data_emissao}`)
      const resultado = await mandar(pedido, process.env.ECRX_CAIXA_FOCUS_TOKEN)
      console.log(JSON.stringify(resultado.resposta, null, 2))
      console.error(resumo(resultado))
      process.exitCode = resultado.resposta?.status === 'autorizado' ? 0 : 1
    }
  } catch (erro) {
    console.error(erro.message)
    process.exitCode = 1
  }
}
