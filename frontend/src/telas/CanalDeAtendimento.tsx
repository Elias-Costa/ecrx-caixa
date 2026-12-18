import type { ReactNode } from 'react'
import { enderecoDoWhatsApp, IDENTIFICACAO, numeroDoWhatsApp } from '../identificacao'

type PropsDoWhatsApp = {
  /** O que já vai escrito na conversa. */
  texto?: string
  className?: string
  /** O que se lê no link; sem ele, o número. */
  children?: ReactNode
}

/**
 * A conversa com o atendimento no WhatsApp, que cuida das dúvidas, do pedido de plano e da desistência. Abre numa aba
 * nova, porque o aplicativo instalado não tem botão de voltar. É só um endereço: nada do aplicativo vai junto, além do
 * texto que quem chama passar.
 */
export function LinkDoWhatsApp({ texto, className, children }: PropsDoWhatsApp) {
  return <a className={className} href={enderecoDoWhatsApp(texto)} target="_blank" rel="noopener">
    {children ?? `WhatsApp ${numeroDoWhatsApp()}`}
  </a>
}

/**
 * O e-mail de atendimento, num provedor no Brasil: o único canal dos pedidos sobre dados pessoais e do encerramento da
 * Conta, que podem trazer dado de Cliente ou de funcionário.
 */
export function LinkDoEmail() {
  return <a href={`mailto:${IDENTIFICACAO.email}`}>{IDENTIFICACAO.email}</a>
}
