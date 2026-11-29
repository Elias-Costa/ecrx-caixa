import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import type { Plugin } from 'vite'

/**
 * O arquivo de licenças de terceiros, que o build põe ao lado do aplicativo. A MIT e a ISC das bibliotecas
 * pedem o aviso de copyright e de permissão em toda cópia, e a Apache 2.0 do leitor de código de barras
 * pede a cópia da licença a quem recebe o programa; servir o aplicativo é distribuí-lo. Sai do
 * package-lock.json e do arquivo de licença de cada pacote, sem biblioteca: a lista é a que o npm instala
 * para produção, e não uma que alguém precise lembrar de atualizar.
 */

export const ARQUIVO_DAS_LICENCAS = 'licencas.txt'

/**
 * Pacotes de desenvolvimento cujo código o build leva junto: o registro do service worker, que vai no
 * aplicativo, e os módulos com que o vite-plugin-pwa monta o próprio service worker. A lista saiu das
 * marcas workbox:módulo:versão que cada módulo deixa nos arquivos do build; um módulo novo nessas marcas
 * entra aqui.
 */
const DO_BUILD = ['workbox-window', 'workbox-core', 'workbox-precaching', 'workbox-routing', 'workbox-strategies']

type EntradaDoLock = { version?: string; license?: string; dev?: boolean; optional?: boolean }
type Lock = { packages: Record<string, EntradaDoLock> }

type Pacote = { nome: string; versao: string; licenca: string; textos: string[] }

const SEPARADOR = '='.repeat(72)

export function gerarLicencas(raiz: string): string {
  const lock = JSON.parse(readFileSync(join(raiz, 'package-lock.json'), 'utf-8')) as Lock
  const pacotes: Pacote[] = []

  for (const [caminho, entrada] of Object.entries(lock.packages)) {
    // A chave vazia é o próprio aplicativo; o resto mora em node_modules, às vezes dentro de outro pacote.
    if (!caminho.startsWith('node_modules/') || entrada.dev) continue
    const pasta = join(raiz, caminho)
    // O opcional de outra plataforma, como o binário de outro sistema, não é instalado nem vai no build.
    if (entrada.optional && !existsSync(pasta)) continue
    pacotes.push(lerPacote(caminho, entrada, pasta))
  }
  for (const nome of DO_BUILD) {
    const caminho = `node_modules/${nome}`
    const entrada = lock.packages[caminho]
    if (!entrada) throw new Error(`O build leva ${nome}, que não está no package-lock.json.`)
    pacotes.push(lerPacote(caminho, entrada, join(raiz, caminho)))
  }
  pacotes.sort((a, b) => a.nome.localeCompare(b.nome) || a.versao.localeCompare(b.versao))

  const zxing = pacotes.find((pacote) => pacote.nome === 'zxing-wasm')
  const partes = [
    'Licenças de terceiros do ECRX Caixa',
    'O aplicativo leva código destes pacotes de software livre. Cada um aparece com o nome, a versão, a '
      + 'licença e o texto dela, como o pacote o publica.',
    ...pacotes.map(trecho),
  ]
  if (zxing) partes.push(trechoDoZxingCpp(raiz, zxing.versao))
  // O servidor manda o texto sem dizer a codificação, e o navegador leria os acentos errado. A marca do
  // começo diz que é UTF-8 e ganha de qualquer adivinhação.
  return '﻿' + partes.join('\n\n') + '\n'
}

function lerPacote(caminho: string, entrada: EntradaDoLock, pasta: string): Pacote {
  const nome = caminho.slice(caminho.lastIndexOf('node_modules/') + 'node_modules/'.length)
  const arquivos = existsSync(pasta)
    ? readdirSync(pasta).filter((arquivo) => /^(licen[cs]e|notice)/i.test(arquivo)).sort()
    : []
  // Sem o texto, o aviso não estaria completo; o build para e diz qual pacote falta, em vez de sair sem ele.
  if (arquivos.length === 0) throw new Error(`O pacote ${nome} não tem arquivo de licença em ${pasta}.`)
  return {
    nome,
    versao: entrada.version ?? '',
    licenca: entrada.license ?? 'sem licença declarada',
    textos: arquivos.map((arquivo) => normalizar(readFileSync(join(pasta, arquivo), 'utf-8'))),
  }
}

function trecho(pacote: Pacote): string {
  return [SEPARADOR, `${pacote.nome} ${pacote.versao}`, `Licença: ${pacote.licenca}`, '', pacote.textos.join('\n\n')]
    .join('\n')
}

/**
 * O leitor de código de barras em WebAssembly é o ZXing-C++ compilado pelo zxing-wasm, que publica só a
 * própria licença MIT. O texto da Apache 2.0 vem desta pasta, igual ao publicado pela Apache, e o projeto
 * não tem arquivo NOTICE. A ligação entre os dois, do zxing-wasm, vai no mesmo arquivo e tem a mesma
 * licença, com os autores dela.
 */
function trechoDoZxingCpp(raiz: string, versaoDoZxingWasm: string): string {
  const apache = normalizar(readFileSync(join(raiz, 'licencas', 'apache-2.0.txt'), 'utf-8'))
  return [
    SEPARADOR,
    `ZXing-C++, no leitor de código de barras (zxing_reader.wasm) do zxing-wasm ${versaoDoZxingWasm}`,
    'https://github.com/zxing-cpp/zxing-cpp',
    'Licença: Apache-2.0',
    '',
    'A ligação do zxing-wasm ao ZXing-C++ (src/cpp/ZXingWasm.cpp), no mesmo arquivo, também é Apache-2.0:',
    'Copyright 2016 Nu-book Inc.',
    'Copyright 2023 Axel Waggershauser',
    'Copyright 2023 Ze-Zheng Wu',
    '',
    apache,
  ].join('\n')
}

/** O arquivo do pacote pode vir com CRLF e linhas em branco no fim; o aviso fica com LF e sem sobra. */
function normalizar(texto: string): string {
  return texto.replace(/^﻿/, '').replace(/\r\n?/g, '\n').trimEnd()
}

/**
 * Gera o arquivo no build, ao lado do index.html, e o serve no servidor de desenvolvimento, onde o link
 * do aplicativo cairia na tela inicial.
 */
export function licencasDeTerceiros(): Plugin {
  let raiz = ''
  return {
    name: 'licencas-de-terceiros',
    configResolved(configuracao) {
      raiz = configuracao.root
    },
    configureServer(servidor) {
      servidor.middlewares.use(`/${ARQUIVO_DAS_LICENCAS}`, (_pedido, resposta) => {
        resposta.setHeader('Content-Type', 'text/plain; charset=utf-8')
        resposta.end(gerarLicencas(raiz))
      })
    },
    generateBundle() {
      this.emitFile({ type: 'asset', fileName: ARQUIVO_DAS_LICENCAS, source: gerarLicencas(raiz) })
    },
  }
}
