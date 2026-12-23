// O que dá para provar sem conta na Focus: o pedido montado, o endereço, a conferência da nota e a leitura
// de cada resposta que a documentação dela descreve. Nenhum teste usa a rede.
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { fileURLToPath } from 'node:url'
import {
  mandar, pedidoDeConsulta, pedidoDeEmissao, problemasDaNota, resumo,
} from './nota-de-homologacao.mjs'

const SCRIPT = fileURLToPath(new URL('./nota-de-homologacao.mjs', import.meta.url))
const EXEMPLO = fileURLToPath(new URL('./nota-de-exemplo.json', import.meta.url))
const AGORA = new Date('2027-01-15T01:30:00Z')

/** O exemplo com o que o contador e o negócio informam; os códigos são só para o teste. */
function notaPreenchida(mudar = () => {}) {
  const nota = JSON.parse(readFileSync(EXEMPLO, 'utf8'))
  nota.cnpj_emitente = '11222333000181'
  Object.assign(nota.items[0], {
    codigo_ncm: '21069090', cfop: '5102', icms_origem: '0', icms_situacao_tributaria: '102',
    pis_situacao_tributaria: '49', cofins_situacao_tributaria: '49',
  })
  mudar(nota)
  return nota
}

/** Uma Focus de mentira, que guarda o pedido e devolve a resposta combinada. */
function focus(status, corpo) {
  const chamadas = []
  const buscar = async (endereco, opcoes) => {
    chamadas.push({ endereco: new URL(endereco), opcoes })
    return new Response(typeof corpo === 'string' ? corpo : JSON.stringify(corpo), { status })
  }
  return { chamadas, buscar }
}

test('o exemplo só tem em branco o que depende do negócio e do contador', () => {
  const exemplo = JSON.parse(readFileSync(EXEMPLO, 'utf8'))
  assert.deepEqual(problemasDaNota(exemplo), [
    'cnpj_emitente: falta', 'items[0].codigo_ncm: falta', 'items[0].cfop: falta',
    'items[0].icms_origem: falta', 'items[0].icms_situacao_tributaria: falta',
    'items[0].pis_situacao_tributaria: falta', 'items[0].cofins_situacao_tributaria: falta',
  ])
  assert.deepEqual(problemasDaNota(notaPreenchida()), [])
})

test('a nota que a Focus ou a SEFAZ recusariam para antes do envio', () => {
  const casos = [
    [(n) => { n.cnpj_emitente = '11.222.333/0001-81' }, /cnpj_emitente: sao 14 caracteres/],
    [(n) => { n.items = [] }, /items: a nota precisa de ao menos um item/],
    [(n) => { delete n.formas_pagamento }, /formas_pagamento: a nota precisa de ao menos uma/],
    [(n) => { n.items[0].descricao = 'Café coado' }, /items\[0\]\.descricao: em homologacao precisa ser/],
    [(n) => { n.items[0].quantidade_comercial = '2' }, /quantidade_comercial: precisa ser um numero/],
    [(n) => { n.items[0].valor_bruto = 11.02 }, /valor_bruto: nao e a quantidade vezes/],
    [(n) => { n.valor_troco = 8 }, /somam 12\.00, sem o troco, e os itens, 11\.00/],
    [(n) => { n.data_emissao = '2027-01-01T10:00:00-03:00' }, /data_emissao: tire do arquivo/],
    [(n) => { n.numero = '7' }, /numero: tire do arquivo/],
  ]
  for (const [mudar, problema] of casos) {
    assert.match(problemasDaNota(notaPreenchida(mudar)).join('\n'), problema)
    assert.throws(() => pedidoDeEmissao(notaPreenchida(mudar)), problema)
  }
  assert.deepEqual(problemasDaNota([]), ['o arquivo nao e um objeto JSON'])
})

test('o desconto do item entra na conta e o campo desconhecido segue como veio', () => {
  const nota = notaPreenchida((n) => {
    n.items[0].valor_desconto = 1
    n.items[0].cbs_aliquota_simples_nacional = 0.6132
    n.valor_troco = 10
  })
  assert.deepEqual(problemasDaNota(nota), [])
  assert.equal(pedidoDeEmissao(nota).corpo.items[0].cbs_aliquota_simples_nacional, 0.6132)
})

test('a emissão normal leva a hora de Brasília e deixa a numeração com a Focus', () => {
  const { corpo, caminho, referencia } = pedidoDeEmissao(notaPreenchida(), { agora: AGORA })
  assert.equal(corpo.data_emissao, '2027-01-14T22:30:00-03:00')
  assert.ok(!('numero' in corpo) && !('serie' in corpo) && !('codigo_unico' in corpo))
  const busca = new URL(caminho, 'https://exemplo.example').searchParams
  assert.equal(busca.get('ref'), referencia)
  assert.equal(busca.get('forma_emissao'), null)
  assert.notEqual(pedidoDeEmissao(notaPreenchida()).referencia, referencia)
})

test('a contingência leva a hora passada, a numeração informada e o código da chave', () => {
  const { corpo, caminho } = pedidoDeEmissao(notaPreenchida(),
    { agora: AGORA, atrasoEmMinutos: 90, contingencia: { serie: '2', numero: '1' } })
  assert.equal(corpo.data_emissao, '2027-01-14T21:00:00-03:00')
  assert.equal(corpo.serie, '2')
  assert.equal(corpo.numero, '1')
  assert.match(corpo.codigo_unico, /^\d{8}$/)
  assert.equal(new URL(caminho, 'https://exemplo.example').searchParams.get('forma_emissao'), 'offline')
})

test('o envio só vai à homologação, com o token como usuário e sem seguir redirecionamento', async () => {
  const { chamadas, buscar } = focus(201, { status: 'autorizado' })
  const pedido = pedidoDeEmissao(notaPreenchida())
  await mandar(pedido, ' abc \n', buscar)
  await mandar(pedidoDeConsulta(pedido.referencia), 'abc', buscar)

  const [envio, consulta] = chamadas
  assert.equal(envio.endereco.origin, 'https://homologacao.focusnfe.com.br')
  assert.equal(envio.endereco.pathname, '/v2/nfce')
  assert.equal(envio.opcoes.method, 'POST')
  assert.equal(envio.opcoes.redirect, 'error')
  assert.equal(envio.opcoes.headers.Authorization, `Basic ${btoa('abc:')}`)
  assert.deepEqual(JSON.parse(envio.opcoes.body), pedido.corpo)
  assert.equal(consulta.endereco.origin, 'https://homologacao.focusnfe.com.br')
  assert.equal(consulta.endereco.pathname, `/v2/nfce/${pedido.referencia}`)
  assert.equal(consulta.opcoes.method, 'GET')
  assert.equal(consulta.opcoes.body, undefined)
})

test('sem token ou com referência estranha, nada é enviado', async () => {
  const { chamadas, buscar } = focus(200, {})
  await assert.rejects(mandar(pedidoDeEmissao(notaPreenchida()), '', buscar), /ECRX_CAIXA_FOCUS_TOKEN/)
  assert.throws(() => pedidoDeConsulta('../empresas'), /referencia invalida/)
  assert.throws(() => pedidoDeConsulta(undefined), /referencia invalida/)
  assert.equal(chamadas.length, 0)
})

test('cada resposta documentada vira uma frase', async () => {
  const casos = [
    [201, { status: 'autorizado', status_sefaz: '100', mensagem_sefaz: 'Autorizado o uso da NF-e' },
      'autorizada pela SEFAZ: 100 Autorizado o uso da NF-e'],
    [201, { status: 'autorizado', contingencia_offline: true, contingencia_offline_efetivada: false },
      'aceita pela Focus em contingencia, ainda sem a SEFAZ: consulte a referencia de novo'],
    [200, { status: 'autorizado', contingencia_offline: true, contingencia_offline_efetivada: true,
      status_sefaz: '150', mensagem_sefaz: 'Autorizado fora de prazo' },
    'autorizada pela SEFAZ: 150 Autorizado fora de prazo'],
    [201, { status: 'erro_autorizacao', status_sefaz: '704', mensagem_sefaz: 'Rejeição: atrasada' },
      'rejeitada pela SEFAZ: 704 Rejeição: atrasada'],
    [422, { codigo: 'empresa_nao_configurada', mensagem: 'Empresa não configurada' },
      'recusada pela Focus: HTTP 422 Empresa não configurada'],
    [401, 'HTTP Basic: Access denied', 'recusada pela Focus: HTTP 401'],
  ]
  for (const [status, corpo, frase] of casos) {
    const resultado = await mandar(pedidoDeEmissao(notaPreenchida()), 'abc', focus(status, corpo).buscar)
    assert.equal(resumo(resultado), frase)
  }
})

test('sem resposta, a mensagem manda consultar a referência e não mostra o token', async () => {
  const pedido = pedidoDeEmissao(notaPreenchida())
  const cai = async () => { throw new TypeError('fetch failed', { cause: { code: 'ECONNRESET' } }) }
  await assert.rejects(mandar(pedido, 'abcxyz', cai), (erro) => {
    assert.match(erro.message, /ECONNRESET/)
    assert.ok(erro.message.includes(`consulte ${pedido.referencia}`))
    assert.ok(!erro.message.includes('abcxyz'))
    return true
  })
})

test('como comando, recusa o que falta com saída 1 e sem rede', () => {
  const rodar = (...argumentos) => spawnSync(process.execPath, [SCRIPT, ...argumentos],
    { encoding: 'utf8', env: { ...process.env, ECRX_CAIXA_FOCUS_TOKEN: '' } })
  const casos = [
    [['conferir', EXEMPLO], /items\[0\]\.codigo_ncm: falta/],
    [['conferir'], /informe o arquivo da nota/],
    [['conferir', SCRIPT], /nao e um JSON valido/],
    [['emitir', EXEMPLO, '-5'], /minutos de atraso: informe um numero inteiro de 0 a 999999999/],
    [['contingencia', EXEMPLO, '30', '0', '1'], /serie: informe um numero inteiro de 1 a 889/],
    [['contingencia', EXEMPLO, '30', '900', '1'], /serie: informe um numero inteiro de 1 a 889/],
    [['contingencia', EXEMPLO, '30', '2'], /numero: informe um numero inteiro de 1 a/],
    [['producao'], /informe conferir, emitir, contingencia ou consultar/],
  ]
  for (const [argumentos, mensagem] of casos) {
    const { status, stderr, stdout } = rodar(...argumentos)
    assert.equal(status, 1, argumentos.join(' '))
    assert.match(stderr, mensagem)
    assert.equal(stdout, '')
  }
})
