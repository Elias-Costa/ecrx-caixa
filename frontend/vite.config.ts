import react from '@vitejs/plugin-react'
import { VitePWA } from 'vite-plugin-pwa'
import { defineConfig } from 'vitest/config'
import { licencasDeTerceiros } from './licencas/licencasDeTerceiros.ts'

// O aplicativo e a API vivem na mesma origem: em produção o build é copiado para dentro do jar
// e o Spring o serve; em desenvolvimento o servidor do Vite faz proxy de /api para a aplicação
// na porta 8080, então o cliente nunca conhece outra origem e não há CORS a configurar.
export default defineConfig({
  plugins: [
    react(),
    licencasDeTerceiros(),
    VitePWA({
      // A versão nova espera o operador mandar atualizar, em vez de recarregar as abas sozinha:
      // recarregar no meio de uma venda custaria a venda.
      registerType: 'prompt',
      // Com esta extensão o servidor já responde application/json, que o navegador aceita como
      // manifest; a extensão webmanifest sairia como binário, porque o servidor não a conhece.
      manifestFilename: 'manifest.json',
      manifest: {
        name: 'ECRX Caixa',
        short_name: 'ECRX Caixa',
        description: 'Sistema de caixa e vendas para pequenos negócios',
        lang: 'pt-BR',
        start_url: '/',
        scope: '/',
        display: 'standalone',
        orientation: 'any',
        background_color: '#080d2a',
        theme_color: '#080d2a',
        icons: [
          { src: '/icones/icone-192.png', sizes: '192x192', type: 'image/png' },
          { src: '/icones/icone-512.png', sizes: '512x512', type: 'image/png' },
          {
            src: '/icones/icone-maskable-512.png',
            sizes: '512x512',
            type: 'image/png',
            purpose: 'maskable',
          },
        ],
      },
      workbox: {
        // Só o shell entra no cache do service worker: a página, os scripts, os estilos, os
        // ícones e o manifest. Dado de negócio nunca é guardado pelo service worker; quando a
        // operação offline chegar, ela terá um armazenamento próprio, com fila e estados
        // explícitos, e não um cache de respostas HTTP. O leitor de código de barras em
        // WebAssembly também entra, para a câmera ler sem rede como a busca do balcão, e as licenças de
        // terceiros, que o rodapé oferece também sem rede.
        globPatterns: ['**/*.{js,css,html,svg,png,json,wasm,txt}'],
        // Rota do cliente sem rede recebe o shell; /api nunca, porque a resposta de um erro de
        // rede na API tem de chegar ao código que chamou, não ser trocada por HTML.
        navigateFallback: '/index.html',
        navigateFallbackDenylist: [/^\/api\//],
        cleanupOutdatedCaches: true,
      },
    }),
  ],
  server: {
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
  test: {
    environment: 'jsdom',
    // O canal falso vem primeiro: o setupTests já carrega a conexão, que abre o canal entre as abas.
    setupFiles: ['./src/setupCanal.ts', './src/setupTests.ts'],
    // O Vitest esvazia o CSS importado; o teste do alvo de toque lê as regras deste arquivo.
    css: { include: [/estilos\.css/] },
    // Cada espera da Testing Library vai até 3 s (setupTests.ts), e um teste com duas esperas lentas sob
    // carga, como no build da imagem, passava dos 5 s padrão sem estar preso. Com 15 s, a espera que não
    // chega estoura antes e mostra a linha em que parou; o limite do teste só pega o que travou de vez.
    testTimeout: 15000,
  },
})
