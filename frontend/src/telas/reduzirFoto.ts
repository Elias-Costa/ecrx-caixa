/**
 * A foto do catálogo antes de sair do aparelho: o lado maior em até 1540 pixels, o máximo que os modelos
 * de leitura aproveitam, e o JPEG em até 400 KB, com folga no limite de 512 KB do pedido. A foto do
 * celular tem 3 ou 4 MB; reduzida aqui, ela cabe na rota e sobe rápido na rede do balcão.
 *
 * A qualidade desce de 0,85 a 0,5 enquanto o arquivo passa do alvo; se ainda passar, o lado encolhe 20%
 * e a qualidade recomeça. Nada fica guardado: a foto vive na memória até a leitura terminar.
 */
export const LADO_MAXIMO = 1540
export const TAMANHO_ALVO = 400 * 1024

/** O lado abaixo do qual a foto já não se lê, e a redução desiste. */
const LADO_MINIMO = 300

/** Desenha a imagem no tamanho pedido e a codifica em JPEG com a qualidade pedida. */
export type Codificador = (largura: number, altura: number, qualidade: number) => Promise<Blob>

/** A conta da redução, separada do desenho para o teste não depender de canvas. */
export async function reduzirComo(largura: number, altura: number, codificar: Codificador): Promise<Blob> {
  let escala = Math.min(1, LADO_MAXIMO / Math.max(largura, altura))
  for (;;) {
    const novaLargura = Math.max(1, Math.round(largura * escala))
    const novaAltura = Math.max(1, Math.round(altura * escala))
    if (Math.max(novaLargura, novaAltura) < LADO_MINIMO) break
    for (let qualidade = 85; qualidade >= 50; qualidade -= 5) {
      const jpeg = await codificar(novaLargura, novaAltura, qualidade / 100)
      if (jpeg.size <= TAMANHO_ALVO) return jpeg
    }
    escala *= 0.8
  }
  throw new Error('Não foi possível reduzir a foto. Tente outra foto, ou cole o texto.')
}

/** A foto escolhida, reduzida. A orientação da câmera vem da própria foto, como a galeria a mostra. */
export async function reduzirFoto(arquivo: Blob): Promise<Blob> {
  let imagem: ImageBitmap
  try {
    imagem = await createImageBitmap(arquivo, { imageOrientation: 'from-image' })
  } catch {
    throw new Error('Este arquivo não é uma imagem. Escolha a foto do cardápio ou do quadro de preços.')
  }
  try {
    return await reduzirComo(imagem.width, imagem.height, (largura, altura, qualidade) => {
      const tela = document.createElement('canvas')
      tela.width = largura
      tela.height = altura
      const pincel = tela.getContext('2d')
      if (!pincel) return Promise.reject(new Error('Este navegador não consegue reduzir a foto.'))
      pincel.drawImage(imagem, 0, 0, largura, altura)
      return new Promise<Blob>((resolver, recusar) => tela.toBlob((jpeg) => (jpeg
        ? resolver(jpeg) : recusar(new Error('Este navegador não consegue reduzir a foto.'))),
      'image/jpeg', qualidade))
    })
  } finally {
    imagem.close()
  }
}
