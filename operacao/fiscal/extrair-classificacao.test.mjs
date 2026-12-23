// A amostra da página, com valores fictícios na forma da oficial, precisa virar exatamente o arquivo que
// a suíte Java lê na importação: se um lado mudar um campo, o teste do outro falha.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { extrair } from './extrair-classificacao.mjs'

const amostra = (nome) =>
  readFileSync(new URL(`../../src/test/resources/fiscal/${nome}`, import.meta.url), 'utf8')
const PAGINA = amostra('pagina-da-classificacao.html')

/** A página com um pedaço trocado, para cada mudança de forma que o script precisa perceber. */
function trocada(de, por) {
  assert.ok(PAGINA.includes(de), `a amostra nao tem ${de}`)
  return PAGINA.replace(de, por)
}

test('a página vira o arquivo que a aplicação lê', () => {
  assert.deepEqual(extrair(PAGINA), JSON.parse(amostra('classificacao.json')))
})

test('a página sem os dados, ou com eles duas vezes, é recusada', () => {
  assert.throws(() => extrair('<html></html>'), /0 listas de dados/)
  assert.throws(() => extrair(PAGINA + PAGINA), /2 listas de dados/)
  assert.throws(() => extrair('var dadosOriginais = [];'), /nenhuma classificacao/)
})

test('a linha fora da forma é recusada com o código dela e o campo', () => {
  const casos = [
    ['"PercRedIbs":60.0', '"PercRedIbs":"60"', /classificacao 200032: PercRedIbs fora de 0 a 100/],
    ['"PercRedCbs":30.0', '"PercRedCbs":130.0', /classificacao 200099: PercRedCbs fora de 0 a 100/],
    ['"IndNfce":true', '"IndNfce":1', /classificacao 000001: IndNfce sem verdadeiro ou falso/],
    ['"DthIniVig":"2026-01-01T00:00:00"', '"DthIniVig":"01/01/2026"',
      /classificacao 200032: DthIniVig nao e uma data/],
    ['"DthFimVig":null,"CtrDthInc"', '"CtrDthInc"',
      /classificacao 000001: a pagina nao traz mais DthFimVig/],
    ['"NomeReduzido":"Regra antiga"', '"NomeReduzido":" "',
      /classificacao 200099: NomeReduzido ausente ou sem texto/],
    ['"CodClassTrib":"200099"', '"CodClassTrib":"200032"',
      /classificacao 200032: codigo repetido/],
    ['"CodClassTrib":"200099"', '"CodClassTrib":"410099"',
      /classificacao 410099: CodClassTrib nao comeca pelo CST 200/],
    ['"CodClassTrib":"200099"', '"CodClassTrib":"20099"',
      /classificacao 20099: CodClassTrib sem 6 digitos/],
    ['"Cst":"200","NomeCst"', '"Cst":"20","NomeCst"', /CST 20: Cst sem 3 digitos/],
  ]
  for (const [de, por, recusa] of casos) {
    assert.throws(() => extrair(trocada(de, por)), recusa)
  }
})
