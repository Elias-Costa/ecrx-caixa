/**
 * O aviso das bibliotecas de terceiros, que o build gera ao lado do aplicativo e o service worker guarda
 * para abrir também sem rede. Abre numa aba nova: o aplicativo instalado não tem botão de voltar, e o
 * texto puro aberto no lugar dele deixaria a pessoa sem saída.
 */
export function LinkDasLicencas() {
  return <a href="/licencas.txt" target="_blank" rel="noopener">Licenças de terceiros</a>
}
