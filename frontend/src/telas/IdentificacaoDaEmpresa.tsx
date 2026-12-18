import { IDENTIFICACAO } from '../identificacao'
import { LinkDoEmail, LinkDoWhatsApp } from './CanalDeAtendimento'

/**
 * Quem oferece o serviço e como falar com ela, no rodapé de toda tela e no pé da entrada: o Decreto 7.962/2013 pede a
 * identificação à vista onde se contrata, que é a tela Plano, e quem não entrou também precisa achá-la.
 */
export function IdentificacaoDaEmpresa() {
  const { razaoSocial, cnpj, endereco } = IDENTIFICACAO
  const empresa = razaoSocial && cnpj && endereco
    ? `${razaoSocial} · CNPJ ${cnpj} · ${endereco}`
    : 'Identificação da empresa a preencher'
  return <p>{empresa} · <LinkDoWhatsApp /> · <LinkDoEmail /></p>
}
