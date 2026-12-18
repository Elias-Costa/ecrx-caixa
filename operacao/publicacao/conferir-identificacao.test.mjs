import assert from 'node:assert/strict'
import { test } from 'node:test'
import { pendencias } from './conferir-identificacao.mjs'

const completa = {
  razaoSocial: 'Empresa de Exemplo Ltda',
  cnpj: '12.345.678/0001-95',
  endereco: 'Rua das Flores, 100, Centro',
  whatsapp: '5511900000000',
  email: 'atendimento@exemplo.com.br',
}

test('a identificação completa passa, também com o CNPJ de letras e o número de oito algarismos', () => {
  assert.deepEqual(pendencias(completa), [])
  assert.deepEqual(pendencias({ ...completa, cnpj: '12.ABC.345/01DE-35', whatsapp: '551130000000' }), [])
})

test('cada campo em branco é nomeado', () => {
  assert.deepEqual(pendencias({ ...completa, razaoSocial: ' ' }), ['a razão social'])
  assert.deepEqual(pendencias({ ...completa, endereco: '' }), ['o endereço'])
  assert.equal(pendencias({ razaoSocial: '', cnpj: '', endereco: '', whatsapp: '', email: '' }).length, 5)
})

test('o CNPJ sem pontuação e o WhatsApp sem o 55 ou com pontuação são recusados', () => {
  assert.equal(pendencias({ ...completa, cnpj: '12345678000195' }).length, 1)
  assert.equal(pendencias({ ...completa, whatsapp: '11900000000' }).length, 1)
  assert.equal(pendencias({ ...completa, whatsapp: '+55 (11) 90000-0000' }).length, 1)
})
