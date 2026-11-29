import { useEffect, type ReactNode } from 'react'

const PRODUTO = 'ECRX Caixa'

/** O texto da aba: a tela primeiro, que é o que muda de uma aba para outra, e o produto depois. */
function tituloDaPagina(tela?: string): string {
  return tela ? `${tela} · ${PRODUTO}` : PRODUTO
}

type Props = {
  /** O nome da tela; sem ele, a aba diz só o produto. */
  titulo?: string
  children: ReactNode
}

/**
 * Dá à página o título da tela que ela mostra, para quem alterna entre abas ou ouve o leitor de tela
 * saber onde está, e leva o foco ao título da tela nova quando a tela muda. Fica em volta da tela, onde
 * a rota a escolhe, e não dentro dela: a troca da senha provisória e o aceite dos termos aparecem no
 * lugar de qualquer outra tela, sem mudar o endereço, e o título e o foco são os deles.
 */
export function Pagina({ titulo, children }: Props) {
  useEffect(() => {
    document.title = tituloDaPagina(titulo)
    focarOTituloDaTela()
  }, [titulo])
  return children
}

/**
 * Sem isto, quem tocou um item do menu fica com o foco no item, e o leitor de tela não diz que a tela
 * mudou; quem tocou um botão ou link da tela, que sumiu com ela, volta ao começo da página.
 *
 * Duas exceções. A tela que abre sozinha, antes de a pessoa tocar ou digitar na página, fica com o
 * navegador, que já lê o título, e o primeiro Tab continua no atalho para o conteúdo. E a tela que pôs o
 * foco em si mesma fica com ele: a busca da venda, onde o leitor de código digita, e o e-mail da entrada
 * no computador. O React roda os efeitos da tela antes deste, que está em volta dela: quando ele roda, o
 * foco que a tela quis já está posto.
 */
function focarOTituloDaTela() {
  // O navegador sem a marca de interação, anterior a ela, move o foco como se a pessoa tivesse agido.
  if (navigator.userActivation?.hasBeenActive === false) return
  const tela = document.querySelector<HTMLElement>('main')
  if (!tela) return
  const foco = document.activeElement
  if (foco && foco !== tela && tela.contains(foco)) return
  // No shell, o h1 é o nome do negócio, no cabeçalho, e o título da tela é o h2 dela; fora do shell, a
  // página tem o próprio h1.
  const cabeca = tela.querySelector<HTMLElement>('h1, .titulo')
  if (!cabeca) {
    // A tela que ainda carrega não tem título: o foco fica no conteúdo, que diz o que está carregando.
    if (tela.hasAttribute('tabindex')) tela.focus()
    return
  }
  // O título não entra na ordem do Tab; o -1 só o deixa receber o foco daqui. O aviso de privacidade e os
  // termos não o declaram, e a regra vale para eles do mesmo jeito.
  if (!cabeca.hasAttribute('tabindex')) cabeca.tabIndex = -1
  cabeca.focus()
}
