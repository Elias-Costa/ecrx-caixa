import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'
import { gerarLicencas } from './licencasDeTerceiros.ts'

// O npm test e o Maven rodam o Vitest na pasta do frontend, onde estão o package-lock.json e node_modules.
const FRONTEND = process.cwd()

type Entrada = { version: string; license?: string; dev?: boolean }
const lock = JSON.parse(readFileSync(join(FRONTEND, 'package-lock.json'), 'utf-8')) as {
  packages: Record<string, Entrada>
}

describe('as licenças do aplicativo de verdade', () => {
  const texto = gerarLicencas(FRONTEND)

  it('traz cada pacote de produção do package-lock.json, com a versão, a licença e o texto dela', () => {
    const deProducao = Object.entries(lock.packages)
      .filter(([caminho, entrada]) => caminho.startsWith('node_modules/') && !entrada.dev)
    expect(deProducao.length).toBeGreaterThan(5)
    for (const [caminho, entrada] of deProducao) {
      const nome = caminho.slice(caminho.lastIndexOf('node_modules/') + 'node_modules/'.length)
      expect(texto).toContain(`${nome} ${entrada.version}\nLicença: ${entrada.license}\n\n`)
    }
    // O aviso de copyright é o que a MIT pede em toda cópia.
    expect(texto).toMatch(/react 19\.[\d.]+\nLicença: MIT\n\nMIT License\n\nCopyright \(c\) Meta Platforms/)
  })

  it('traz o registro e os módulos do service worker, que vêm das ferramentas e vão no build', () => {
    for (const nome of ['workbox-window', 'workbox-core', 'workbox-precaching', 'workbox-routing', 'workbox-strategies']) {
      expect(texto).toContain(`${nome} ${lock.packages[`node_modules/${nome}`].version}\nLicença: MIT`)
    }
  })

  it('não traz o que fica só no desenvolvimento', () => {
    expect(texto).not.toMatch(/^vitest /m)
    expect(texto).not.toMatch(/^typescript /m)
    expect(texto).not.toMatch(/^jsdom /m)
  })

  it('traz o texto inteiro da Apache 2.0 do ZXing-C++, que o leitor de código de barras compila', () => {
    expect(texto).toContain(`ZXing-C++, no leitor de código de barras (zxing_reader.wasm) do zxing-wasm ${
      lock.packages['node_modules/zxing-wasm'].version}`)
    expect(texto).toContain('Licença: Apache-2.0')
    expect(texto).toContain('Apache License\n                           Version 2.0, January 2004')
    expect(texto).toContain('END OF TERMS AND CONDITIONS')
  })

  it('começa pela marca de UTF-8 e usa só LF, para os acentos chegarem certos ao navegador', () => {
    expect(texto.startsWith('﻿Licenças de terceiros do ECRX Caixa\n')).toBe(true)
    expect(texto).not.toContain('\r')
  })
})

describe('o pacote sem arquivo de licença', () => {
  let raiz = ''
  afterEach(() => rmSync(raiz, { recursive: true, force: true }))

  it('para o build e diz qual pacote falta, em vez de gerar um aviso incompleto', () => {
    raiz = mkdtempSync(join(tmpdir(), 'licencas-'))
    mkdirSync(join(raiz, 'node_modules', 'sem-licenca'), { recursive: true })
    writeFileSync(join(raiz, 'package-lock.json'), JSON.stringify({ packages: {
      '': { name: 'aplicativo' },
      'node_modules/sem-licenca': { version: '1.0.0', license: 'MIT' },
    } }))

    expect(() => gerarLicencas(raiz)).toThrow(/O pacote sem-licenca não tem arquivo de licença/)
  })
})
