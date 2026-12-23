// Monta o arquivo da tabela oficial de classificação tributária do IBS e da CBS (cClassTrib), que a
// importação das tabelas fiscais lê, a partir da página pública do portal da SVRS.
//
// Uso:
//   node operacao/fiscal/extrair-classificacao.mjs <arquivo de saida.json> [pagina salva.html]
//
// Sem a página salva, baixa a do portal, sem login. A página traz a tabela inteira num script, com as
// datas de vigência e de publicação que o botão JSON dela não exporta.
//
// Toda linha é conferida antes de o arquivo ser escrito. Se a página mudar de forma, o script para com
// erro e não escreve nada: uma tabela pela metade encerraria, na importação, códigos que continuam
// valendo.
//
// Sem dependência: só o Node. O teste ao lado confere a mesma amostra que a suíte Java lê.
import { readFile, writeFile } from 'node:fs/promises'
import { pathToFileURL } from 'node:url'

const PAGINA = 'https://dfe-portal.svrs.rs.gov.br/Cff/ClassificacaoTributaria'
const ESPERA_EM_MS = 60_000
const DADOS_DA_PAGINA = /^\s*var dadosOriginais = (\[.*\]);\s*$/gm
const DATA_E_HORA = /^(\d{4}-\d{2}-\d{2})T\d{2}:\d{2}:\d{2}/

/** As classificações da página, uma por linha, com a situação tributária repetida em cada uma. */
export function extrair(html) {
  const achados = [...html.matchAll(DADOS_DA_PAGINA)]
  if (achados.length !== 1) {
    throw new Error(`a pagina tem ${achados.length} listas de dados, e nao uma: ela mudou de forma`)
  }
  const situacoes = JSON.parse(achados[0][1])
  const classificacoes = []
  const codigos = new Set()
  for (const situacao of situacoes) {
    const cst = texto(situacao, 'Cst', 'CST')
    exigir(/^\d{3}$/.test(cst), `CST ${cst}`, 'Cst sem 3 digitos')
    const descricaoDoCst = texto(situacao, 'NomeCst', `CST ${cst}`)
    const filhas = situacao.ClassificacoesTributarias
    exigir(Array.isArray(filhas), `CST ${cst}`, 'sem a lista ClassificacoesTributarias')
    for (const filha of filhas) {
      const codigo = texto(filha, 'CodClassTrib', `CST ${cst}`)
      const onde = `classificacao ${codigo}`
      exigir(/^\d{6}$/.test(codigo), onde, 'CodClassTrib sem 6 digitos')
      exigir(codigo.startsWith(cst), onde, `CodClassTrib nao comeca pelo CST ${cst}`)
      exigir(!codigos.has(codigo), onde, 'codigo repetido')
      codigos.add(codigo)
      classificacoes.push({
        codigo,
        cst,
        descricaoDoCst,
        nome: texto(filha, 'NomeReduzido', onde),
        descricao: texto(filha, 'NomeClassTrib', onde),
        reducaoDoIbs: porcentagem(filha, 'PercRedIbs', onde),
        reducaoDaCbs: porcentagem(filha, 'PercRedCbs', onde),
        valeNaNfe: simOuNao(filha, 'IndNfe', onde),
        valeNaNfce: simOuNao(filha, 'IndNfce', onde),
        valeNaNfse: simOuNao(filha, 'IndNfse', onde),
        inicioDaVigencia: data(filha, 'DthIniVig', onde),
        fimDaVigencia: ausente(filha, 'DthFimVig', onde) ? null : data(filha, 'DthFimVig', onde),
        publicadaEm: data(filha, 'DthPublicacao', onde),
        linkDaLei: ausente(filha, 'TexUrlLegislacao', onde)
          ? null : texto(filha, 'TexUrlLegislacao', onde),
      })
    }
  }
  if (classificacoes.length === 0) throw new Error('a pagina nao tem nenhuma classificacao')
  return { classificacoes }
}

function texto(objeto, campo, onde) {
  const valor = objeto[campo]
  exigir(typeof valor === 'string' && valor.trim() !== '', onde, `${campo} ausente ou sem texto`)
  return valor.trim()
}

function porcentagem(objeto, campo, onde) {
  const valor = objeto[campo]
  exigir(typeof valor === 'number' && valor >= 0 && valor <= 100, onde, `${campo} fora de 0 a 100`)
  return valor
}

function simOuNao(objeto, campo, onde) {
  const valor = objeto[campo]
  exigir(typeof valor === 'boolean', onde, `${campo} sem verdadeiro ou falso`)
  return valor
}

function data(objeto, campo, onde) {
  const partes = DATA_E_HORA.exec(objeto[campo] ?? '')
  exigir(partes !== null, onde, `${campo} nao e uma data`)
  return partes[1]
}

// O campo que some da página é mudança de forma, e não um valor vazio: só o nulo escrito é ausência.
function ausente(objeto, campo, onde) {
  exigir(campo in objeto, onde, `a pagina nao traz mais ${campo}`)
  return objeto[campo] === null
}

function exigir(confere, onde, problema) {
  if (!confere) throw new Error(`${onde}: ${problema}`)
}

async function paginaDoPortal() {
  const resposta = await fetch(PAGINA, { signal: AbortSignal.timeout(ESPERA_EM_MS) })
  if (!resposta.ok) throw new Error(`o portal respondeu ${resposta.status}`)
  return resposta.text()
}

// Roda como comando só quando chamado direto; o teste importa a função sem executar nada.
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [saida, paginaSalva] = process.argv.slice(2)
  try {
    if (!saida) throw new Error('informe o arquivo de saida')
    const html = paginaSalva ? await readFile(paginaSalva, 'utf8') : await paginaDoPortal()
    const tabela = extrair(html)
    await writeFile(saida, `${JSON.stringify(tabela, null, 2)}\n`)
    console.log(`${tabela.classificacoes.length} classificacoes em ${saida}`)
  } catch (erro) {
    console.error(erro.message)
    console.error('Uso: node operacao/fiscal/extrair-classificacao.mjs <arquivo de saida.json>'
      + ' [pagina salva.html]')
    process.exit(1)
  }
}
