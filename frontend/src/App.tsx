import { Navigate, Route, Routes } from 'react-router'
import { ExigeAdmin } from './shell/ExigeAdmin'
import { ExigeSessao } from './shell/ExigeSessao'
import { Pagina } from './shell/Pagina'
import { Shell } from './shell/Shell'
import { Inicio } from './telas/Inicio'
import { TelaDeLogin } from './telas/TelaDeLogin'
import { TelaDePrivacidade } from './telas/TelaDePrivacidade'
import { TelaDosTermos } from './telas/TelaDosTermos'
import { TelaDoAparelho } from './telas/TelaDoAparelho'
import { TelaDeProdutos } from './telas/TelaDeProdutos'
import { TelaDeClientes } from './telas/TelaDeClientes'
import { TelaDeCaixa } from './telas/TelaDeCaixa'
import { TelaDeVenda } from './telas/TelaDeVenda'
import { TelaDeRelatorios } from './telas/TelaDeRelatorios'
import { TelaDeUsuarios } from './telas/TelaDeUsuarios'
import { TelaDeConfiguracao } from './telas/TelaDeConfiguracao'
import { TelaDoPlano } from './telas/TelaDoPlano'
import { TelaDeImportacao } from './telas/TelaDeImportacao'
import { TelaDoPedido } from './telas/TelaDoPedido'
import { TelaDeEstoque } from './telas/TelaDeEstoque'
import { TelaDeFiado } from './telas/TelaDeFiado'
import { TelaDeSincronizacao } from './telas/TelaDeSincronizacao'
import { TelaDaSenha } from './telas/TelaDaSenha'
import { TelaDePrimeirosPassos } from './telas/TelaDePrimeirosPassos'

/**
 * As rotas do aplicativo. Todas, menos o login, o aviso de privacidade e os termos de uso, que se
 * leem antes de entrar, e o apagar os dados do aparelho, que serve também ao aparelho que não entra
 * mais, vivem dentro do shell e exigem sessão; as do administrador ficam sob a guarda dele. O servidor não conhece estes caminhos: qualquer um
 * deles, pedido direto, recebe o shell e o roteador escolhe a tela.
 *
 * Cada tela dá o seu título à aba, o rótulo do menu dentro do shell e o título da página fora dele, e
 * recebe o foco quando a tela muda.
 */
export function App() {
  return (
    <Routes>
      <Route path="/entrar" element={<Pagina titulo="Entrar"><TelaDeLogin /></Pagina>} />
      <Route path="/privacidade" element={<Pagina titulo="Aviso de privacidade"><TelaDePrivacidade /></Pagina>} />
      <Route path="/termos" element={<Pagina titulo="Termos de uso"><TelaDosTermos /></Pagina>} />
      <Route path="/aparelho" element={<Pagina titulo="Apagar os dados deste aparelho"><TelaDoAparelho /></Pagina>} />

      <Route element={<ExigeSessao />}>
        <Route element={<Shell />}>
          <Route index element={<Pagina><Inicio /></Pagina>} />
          <Route path="vender" element={<Pagina titulo="Vender"><TelaDeVenda /></Pagina>} />
          <Route path="vender/pedido" element={<Pagina titulo="Ler pedido colado"><TelaDoPedido /></Pagina>} />
          <Route path="caixa" element={<Pagina titulo="Caixa"><TelaDeCaixa /></Pagina>} />
          <Route path="produtos" element={<Pagina titulo="Produtos"><TelaDeProdutos /></Pagina>} />
          <Route path="clientes" element={<Pagina titulo="Clientes"><TelaDeClientes /></Pagina>} />
          <Route path="fiado" element={<Pagina titulo="Fiado"><TelaDeFiado /></Pagina>} />
          <Route path="sincronizacao" element={<Pagina titulo="Sincronização"><TelaDeSincronizacao /></Pagina>} />
          <Route path="senha" element={<Pagina titulo="Minha conta"><TelaDaSenha /></Pagina>} />
          <Route path="primeiros-passos" element={<Pagina titulo="Primeiros passos"><TelaDePrimeirosPassos /></Pagina>} />

          <Route element={<ExigeAdmin />}>
            <Route path="usuarios" element={<Pagina titulo="Usuários"><TelaDeUsuarios /></Pagina>} />
            <Route path="configuracao" element={<Pagina titulo="Configuração"><TelaDeConfiguracao /></Pagina>} />
            <Route path="plano" element={<Pagina titulo="Plano"><TelaDoPlano /></Pagina>} />
            <Route path="produtos/importar" element={<Pagina titulo="Cadastrar por foto ou texto"><TelaDeImportacao /></Pagina>} />
          </Route>

          <Route element={<ExigeAdmin recurso="RELATORIOS" />}>
            <Route path="relatorios" element={<Pagina titulo="Relatórios"><TelaDeRelatorios /></Pagina>} />
          </Route>

          <Route element={<ExigeAdmin comEstoque recurso="ESTOQUE" />}>
            <Route path="estoque" element={<Pagina titulo="Estoque"><TelaDeEstoque /></Pagina>} />
          </Route>

          <Route path="*" element={<Navigate to="/" replace />} />
        </Route>
      </Route>
    </Routes>
  )
}
