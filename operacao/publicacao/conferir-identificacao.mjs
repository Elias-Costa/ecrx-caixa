// Confere a identificação da empresa e os canais de atendimento que o aplicativo mostra, antes de publicar.
//
// O CI publica sozinho todo commit verde do main. Sem esta conferência, um campo em branco iria ao ar nos termos que a
// Conta aceita e no rodapé de toda tela. O build não a chama: em branco, o aplicativo continua compilando na máquina e
// diz na tela que falta preencher.
//
// Uso, na raiz do repositório, com o Node 24, que lê o arquivo TypeScript direto:
//   node operacao/publicacao/conferir-identificacao.mjs
import { pathToFileURL } from 'node:url'

const REGRAS = [
  ['razaoSocial', 'a razão social', /\S/],
  // O CNPJ novo tem letras nas doze primeiras posições.
  ['cnpj', 'o CNPJ, como 12.345.678/0001-95', /^[0-9A-Z]{2}\.[0-9A-Z]{3}\.[0-9A-Z]{3}\/[0-9A-Z]{4}-\d{2}$/],
  ['endereco', 'o endereço', /\S/],
  ['whatsapp', 'o número do WhatsApp, só algarismos, com o 55 e o DDD', /^55\d{10,11}$/],
  ['email', 'o e-mail de atendimento', /^\S+@\S+\.\S+$/],
]

/** O que falta ou está fora do formato, como se lê na mensagem; vazio quando está tudo certo. */
export function pendencias(identificacao) {
  return REGRAS
    .filter(([campo, , formato]) => !formato.test(identificacao[campo] ?? ''))
    .map(([, nome]) => nome)
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const { IDENTIFICACAO } = await import('../../frontend/src/identificacao.ts')
  const faltam = pendencias(IDENTIFICACAO)
  if (faltam.length > 0) {
    console.error(`Falta em frontend/src/identificacao.ts: ${faltam.join('; ')}.`)
    process.exit(1)
  }
  console.log('Identificação da empresa preenchida.')
}
