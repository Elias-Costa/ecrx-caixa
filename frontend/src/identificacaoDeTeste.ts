import { afterEach, beforeEach } from 'vitest'
import { IDENTIFICACAO } from './identificacao'

/** Uma empresa inventada, para o teste não depender do que está preenchido. */
export const EMPRESA_DE_TESTE = {
  razaoSocial: 'Empresa de Exemplo Ltda',
  cnpj: '12.345.678/0001-95',
  endereco: 'Rua das Flores, 100, Centro',
  whatsapp: '5511900000000',
  email: 'atendimento@exemplo.com.br',
}

/** Põe a empresa inventada no lugar da de verdade em cada teste do arquivo e devolve a outra no fim. */
export function comEmpresaDeTeste(): void {
  const original = { ...IDENTIFICACAO }
  beforeEach(() => { Object.assign(IDENTIFICACAO, EMPRESA_DE_TESTE) })
  afterEach(() => { Object.assign(IDENTIFICACAO, original) })
}
