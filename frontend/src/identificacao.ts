/**
 * A empresa que oferece o ECRX Caixa e os canais de atendimento dela: a lei pede os dois à vista no lugar em que se
 * contrata, e os termos e o aviso de privacidade os repetem. Um lugar só, para nenhuma tela mostrar um dado velho.
 *
 * Em branco, a tela diz que falta preencher, e o CI recusa a publicação (operacao/publicacao). Mudar a razão social, o
 * CNPJ ou o endereço muda quem é a outra parte dos termos: troque também a versão deles, para a Conta aceitar de novo.
 */
export type Identificacao = {
  razaoSocial: string
  /** Com a pontuação, como a tela mostra. */
  cnpj: string
  /** O endereço completo da sede, numa linha. */
  endereco: string
  /** Só os algarismos, com o 55 e o DDD, como o endereço wa.me pede. */
  whatsapp: string
  email: string
}

export const IDENTIFICACAO: Identificacao = {
  razaoSocial: '',
  cnpj: '',
  endereco: '',
  whatsapp: '',
  email: 'contato@ecrxtecnologia.com.br',
}

/** Quem oferece o serviço, no meio da frase dos termos e do aviso. */
export function empresaQueOferece(): string {
  const { razaoSocial, cnpj, endereco } = IDENTIFICACAO
  if (!razaoSocial || !cnpj || !endereco) return '(identificação da empresa a preencher)'
  return `${razaoSocial}, CNPJ ${cnpj}, com sede em ${endereco}`
}

/** O número como se lê no Brasil, sem o código do país: (11) 90000-0000. */
export function numeroDoWhatsApp(): string {
  const partes = /^55(\d{2})(\d{4,5})(\d{4})$/.exec(IDENTIFICACAO.whatsapp)
  return partes ? `(${partes[1]}) ${partes[2]}-${partes[3]}` : '(número a preencher)'
}

/** O endereço que abre a conversa com o atendimento, com o texto já escrito quando há um. */
export function enderecoDoWhatsApp(texto?: string): string {
  const conversa = `https://wa.me/${IDENTIFICACAO.whatsapp}`
  return texto ? `${conversa}?text=${encodeURIComponent(texto)}` : conversa
}
