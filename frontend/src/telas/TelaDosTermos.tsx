import { type ReactNode, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { useRegisterSW } from 'virtual:pwa-register/react'
import { ErroDaApi, SemConexao } from '../api/cliente'
import { contas } from '../api/contas'
import { empresaQueOferece } from '../identificacao'
import { sessaoAtual } from '../sessao/armazenamento'
import { useSessao } from '../sessao/useSessao'
import { VERSAO_DOS_TERMOS } from './versaoDosTermos'
import { VoltarDaPaginaPublica } from './VoltarDaPaginaPublica'

type Props = {
  /** A Conta ainda não aceitou esta versão, e esta é a única tela do administrador até o aceite. */
  obrigatoria?: boolean
}

/**
 * Os termos de uso, com o anexo de tratamento de dados: o que o ECRX Caixa faz com os dados que a
 * Conta registra, e o que não faz.
 *
 * Pública, a tela pode ser lida antes de contratar. Obrigatória, aparece ao administrador logo
 * depois do login, sem o menu, até ele aceitar a versão vigente; o aceite vale para a Conta inteira,
 * e o operador nunca vê esta tela, para o balcão não parar quando sai uma versão nova. A versão vai
 * no pedido de aceite: um aparelho com o texto antigo recebe a recusa, em vez de aceitar um texto
 * que não mostrou.
 */
export function TelaDosTermos({ obrigatoria = false }: Props) {
  return obrigatoria ? <TermosObrigatorios /> : <TextoDosTermos fim={<VoltarDaPaginaPublica />} />
}

/**
 * Os termos que o administrador precisa aceitar, com o jeito de trazer a versão nova do aplicativo.
 *
 * O aplicativo instalado guarda a versão em que foi aberto, e uma versão nova dos termos chega junto
 * com uma versão nova dele. Recarregar não a traz: a versão nova espera até alguém pedir para
 * atualizar, e o aviso que pede fica no cabeçalho, que esta tela não mostra. Sem ele aqui, o
 * administrador ficaria preso no texto antigo, que o servidor recusa. Por isso esta tela mostra no
 * alto o mesmo aviso do cabeçalho quando a versão nova já chegou, e troca a recusa por um botão que a
 * procura, aplica e recarrega.
 */
function TermosObrigatorios() {
  const { identidade, sair, atualizarIdentidade } = useSessao()
  const [erro, setErro] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)
  // O servidor recusou a versão mostrada: só a versão nova do aplicativo traz o texto que ele aceita.
  const [textoAntigo, definirTextoAntigo] = useState(false)
  const [atualizando, definirAtualizando] = useState(false)
  const [aplicarQuandoChegar, definirAplicarQuandoChegar] = useState(false)
  const [registro, definirRegistro] = useState<ServiceWorkerRegistration>()
  const botaoDeAtualizar = useRef<HTMLButtonElement>(null)
  const {
    needRefresh: [precisaAtualizar],
    updateServiceWorker,
  } = useRegisterSW({ onRegisteredSW: (_endereco, registration) => definirRegistro(registration) })

  // A versão procurada pelo botão termina de baixar depois do clique; aplicada aqui, recarrega já com ela.
  useEffect(() => {
    if (aplicarQuandoChegar && precisaAtualizar) void updateServiceWorker(true)
  }, [aplicarQuandoChegar, precisaAtualizar, updateServiceWorker])

  // O botão de aceitar sai da tela com a recusa; o foco vai para a única saída que sobra.
  useEffect(() => {
    if (textoAntigo) botaoDeAtualizar.current?.focus()
  }, [textoAntigo])

  async function aceitar() {
    setErro(null)
    const sessao = sessaoAtual()
    if (!sessao || !identidade) return
    setEnviando(true)
    try {
      await contas.aceitarTermos(VERSAO_DOS_TERMOS)
      // Outro login nesta aba durante o pedido tem a identidade dele, que este aceite não muda.
      if (sessaoAtual() === sessao) atualizarIdentidade({ ...identidade, termosPendentes: false }, sessao)
    } catch (falha) {
      if (falha instanceof ErroDaApi && falha.status === 409) {
        definirTextoAntigo(true)
        // Começa a baixar a versão nova enquanto a pessoa lê o aviso; sem rede, o botão tenta de novo.
        registro?.update().catch(() => undefined)
      } else {
        setErro(mensagemDe(falha))
      }
    } finally {
      setEnviando(false)
    }
  }

  async function atualizarOAplicativo() {
    definirAtualizando(true)
    if (precisaAtualizar) {
      await updateServiceWorker(true)
      return
    }
    // Sem service worker, como no navegador que não o tem, recarregar já busca a versão nova.
    if (!registro) {
      window.location.reload()
      return
    }
    await registro.update().catch(() => undefined)
    if (registro.installing || registro.waiting) {
      definirAplicarQuandoChegar(true)
      return
    }
    window.location.reload()
  }

  const avisoDeVersaoNova = precisaAtualizar && !textoAntigo
    ? <div className="faixa" role="status">
      <span>Nova versão disponível.</span>
      <button type="button" className="botao" onClick={() => void updateServiceWorker(true)}>
        Atualizar
      </button>
    </div>
    : null

  return <TextoDosTermos aviso={avisoDeVersaoNova} fim={
    <section className="cadastro__formulario">
      <p>Para continuar, aceite estes termos em nome da Conta.</p>
      {erro && <p className="mensagem-erro" role="alert">{erro}</p>}
      {textoAntigo
        ? <>
          <p className="mensagem-erro" role="alert">
            Há uma versão nova do aplicativo com os termos atualizados.
          </p>
          <button ref={botaoDeAtualizar} className="botao" type="button" disabled={atualizando}
            onClick={() => void atualizarOAplicativo()}>
            {atualizando ? 'Atualizando...' : 'Atualizar o aplicativo'}
          </button>
        </>
        : <button className="botao" type="button" disabled={enviando} onClick={() => void aceitar()}>
          {enviando ? 'Aceitando...' : 'Aceito os termos'}
        </button>}
      <p><button className="botao botao--secundario" type="button" onClick={sair}>Sair</button></p>
    </section>
  } />
}

type PropsDoTexto = {
  /** O aviso de versão nova, no alto, quando há. */
  aviso?: ReactNode
  /** O que vem depois do texto: o aceite, ou o caminho de volta na página pública. */
  fim: ReactNode
}

function TextoDosTermos({ aviso, fim }: PropsDoTexto) {
  return <main className="cadastro documento">
    {aviso}
    <h1>Termos de uso</h1>
    <p className="cadastro__apoio">Versão de {mostrarData(VERSAO_DOS_TERMOS)}. Valem para a Conta, o
      negócio que usa o ECRX Caixa, e são aceitos pelo administrador dela.</p>

    <h2>O serviço</h2>
    <p>O ECRX Caixa é um sistema de caixa e vendas para pequenos negócios, oferecido
      por {empresaQueOferece()}, que atende pelos canais indicados no aviso de privacidade. Cada
      negócio que o usa é uma Conta, com um administrador, que cadastra os outros usuários, e com
      operadores, que vendem e cuidam do caixa.</p>

    <h2>O aceite e as versões</h2>
    <p>O administrador aceita estes termos em nome da Conta no primeiro acesso. O sistema guarda a
      versão aceita, o momento e quem aceitou, e esta tela tem um botão para imprimir ou salvar o
      texto. Uma versão nova tem data própria: o administrador a vê no acesso seguinte e só continua
      depois de aceitá-la. Até lá vale a versão anterior, e os operadores continuam
      trabalhando. <strong>A Conta paga que não aceitar uma versão nova que restrinja os direitos dela
      pode encerrar sem custo e recebe de volta, por Pix, em até dois dias úteis, a parte não usada do
      período pago.</strong></p>

    <h2>Plano e pagamento</h2>
    <p>O plano é um só, com a mensalidade mostrada na tela Plano antes do pedido, e a Conta começa
      com quatorze dias de teste dele, com tudo o que ele inclui. O administrador faz o pedido no
      aplicativo, manda o texto dele pelo WhatsApp do atendimento e paga por Pix; conferido o Pix, recebe
      um código que registra o pagamento. O teste vence no décimo quinto dia, com aviso três dias
      antes, e o plano vence todo mês nesse mesmo dia, com aviso sete dias antes.</p>
    <p>Sem o pagamento, a Conta continua funcionando por três dias úteis depois do vencimento, de
      segunda a sexta, e no dia seguinte <strong>fica só leitura até pagar</strong>: não começa venda,
      não abre caixa e não registra sangria, suprimento, recebimento de fiado nem cobrança Pix, mas
      fecha o caixa que estava aberto, mostra os relatórios e mantém o cadastro. Pago nos três dias, o
      mês conta do vencimento; pago no só leitura, o mês começa no dia em que o código é aplicado, que
      passa a ser o dia do vencimento. <strong>A Conta que passa noventa dias em só leitura, sem pagar
      e sem pedir o encerramento, é encerrada como descrito em Encerramento</strong>, e o aviso do só
      leitura mostra ao administrador, desde o primeiro dia, a data em que isso acontece. O sistema
      ainda não emite documento fiscal.</p>
    <p>A cobrança Pix integrada usa a conta da própria Conta na Efí ou no Inter, a instituição que ela
      contratou, que <strong>pode cobrar tarifa própria pelas cobranças</strong>, conforme o contrato
      entre as duas. O ECRX Caixa não cobra nada além da mensalidade.</p>
    <p><strong>A mensalidade pode mudar, com aviso de trinta dias ao e-mail do administrador.</strong> A
      nova vale do primeiro vencimento depois do aviso, e a Conta que não aceitar pode encerrar sem
      custo.</p>

    <h2>Arrependimento e devolução</h2>
    <p>Nos sete dias seguintes ao primeiro pagamento, a Conta pode desistir do contrato, pedindo pelo
      WhatsApp do atendimento ou pelo e-mail: recebe de volta o valor pago, inteiro, e é encerrada como
      descrito em Encerramento. <strong>Depois desse prazo, o encerramento não devolve parte do mês
      pago</strong>: o acesso continua até o fim do período pago, e o encerramento acontece nesse
      dia.</p>
    <p>O Pix pago em duplicidade, com valor diferente do pedido ou sem pedido de plano aberto volta
      inteiro.</p>
    <p>Toda devolução é feita por Pix, para a chave de quem pagou, em até dois dias úteis do pedido,
      contados de segunda a sexta.</p>

    <h2>Disponibilidade</h2>
    <p>O ECRX Caixa roda numa única máquina, sem redundância, e não garante funcionamento
      contínuo. As atualizações de rotina saem de madrugada, entre 0h e 5h no horário de Brasília; uma
      correção urgente pode sair em outro horário. Sem conexão com o servidor, o aplicativo continua
      vendendo no aparelho em que já se entrou e envia o que registrou quando a conexão volta. Se a
      máquina for perdida, o serviço volta a partir da última cópia de segurança, feita de hora em hora,
      e o que o servidor recebeu depois dela pode se perder e precisar ser lançado de novo.</p>

    <h2>Encerramento</h2>
    <p>O administrador pode pedir o encerramento da Conta a qualquer momento, pelo e-mail de atendimento
      indicado no aviso de privacidade. Com um período pago em curso, a Conta continua com acesso até o
      fim dele; no teste e no só leitura, o encerramento vale do pedido. Em até quinze dias do fim do
      período pago, ou do pedido, todos os registros da Conta no banco e os segredos dela no servidor,
      como as credenciais do Pix, são apagados. <strong>Não há exportação</strong>: guarde antes os
      relatórios e comprovantes que quiser. As cópias de segurança não são editadas e expiram
      sozinhas, as de hora em hora em três dias e as diárias em trinta, mais até um dia para o
      armazenamento apagar o que expirou.</p>
    <p><strong>O ECRX Caixa pode encerrar uma Conta, ou o serviço inteiro, com trinta dias de aviso ao
      e-mail do administrador.</strong> Nesse prazo o acesso continua, para a Conta guardar o que quiser,
      e depois o encerramento segue como acima. <strong>O acesso da Conta só é suspenso na hora, com
      aviso ao administrador, em caso de uso ilegal ou de ataque ao serviço.</strong> O atraso da
      mensalidade não encerra a Conta de imediato: ela fica só leitura até o pagamento e só é encerrada
      depois de noventa dias assim, como em Plano e pagamento.</p>

    <h2>Lei e foro</h2>
    <p>Estes termos seguem a lei brasileira. Fica eleito o foro do domicílio da Conta.</p>

    <h2>Contato</h2>
    <p>Os pedidos e as comunicações sobre estes termos vão aos canais de atendimento indicados
      no <Link to="/privacidade">aviso de privacidade</Link>, que confirmam o recebimento na hora e
      respondem em até cinco dias. Os pedidos sobre dados pessoais vão só ao e-mail, com os prazos do
      aviso.</p>

    <h2>Anexo: tratamento de dados pessoais</h2>

    <h3>Papéis</h3>
    <p>A Conta decide sobre os dados dos seus Clientes e funcionários: é a controladora deles. O
      ECRX Caixa trata esses dados em nome da Conta, como operador, conforme as instruções destes termos.
      O ECRX Caixa decide sobre o cadastro da Conta e do seu administrador, isto é, o nome do
      negócio e o nome e o e-mail de acesso do administrador, que existe para executar este
      contrato. Decide também sobre os registros de segurança e de acesso, que protegem o serviço e
      cumprem a lei, como o aviso de privacidade descreve.</p>

    <h3>As instruções da Conta</h3>
    <p>As instruções são as funcionalidades do sistema: cadastrar produtos, Clientes e usuários;
      registrar vendas, pagamentos, fiado e recebimentos; preparar no aparelho a mensagem de cobrança
      do fiado, que a Conta envia pelo aplicativo que escolher; abrir, movimentar e fechar o caixa;
      controlar o estoque; mostrar relatórios; enviar por e-mail o resumo de cada caixa fechado e, na
      segunda-feira, o da semana que terminou, os dois sem nome de pessoa, a cada administrador que não
      os desligou em Minha conta; guardar no aparelho o que é preciso para trabalhar sem rede e enviar
      ao servidor depois; remover Clientes e usuários e encerrar a Conta, a pedido dela.</p>
    <p>O ECRX Caixa não usa os dados da Conta para outra finalidade, não os vende, não os
      compartilha além dos fornecedores abaixo, salvo quando a lei obriga, como numa ordem judicial, não
      entra em contato com os Clientes da Conta e não leva os dados dos Clientes e funcionários para
      fora do Brasil. Só acessa os dados da Conta para manter o serviço, investigar um incidente de
      segurança, atender um pedido da própria Conta ou cumprir uma obrigação legal, como uma ordem
      judicial.</p>

    <h3>Fornecedores e onde ficam</h3>
    <p>O servidor, com o aplicativo e o banco de dados, fica numa VPS da HostGator no Brasil. As
      cópias de segurança, cifradas, e o registro das remoções ficam no armazenamento da Amazon Web
      Services no Brasil, e os resumos por e-mail saem pelo serviço de e-mail da Amazon Web
      Services no Brasil. A troca de um fornecedor que guarde dados da Conta vem numa versão nova
      destes termos. A cobrança Pix integrada usa a conta da própria Conta na Efí ou no Inter, a
      instituição que ela contratou; em cada cobrança, o ECRX Caixa manda a essa instituição só o
      valor, a chave Pix e a validade.</p>

    <h3>Sigilo</h3>
    <p>O ECRX Caixa mantém em sigilo os dados da Conta, e quem tiver acesso a eles em nome do
      ECRX Caixa fica sujeito ao mesmo sigilo.</p>

    <h3>Segurança</h3>
    <p>Em linhas gerais: cada Conta só enxerga os próprios dados, em toda consulta; a conexão é
      cifrada; a senha é guardada só como um resumo protegido, com no mínimo quinze caracteres, e a
      senha nova é conferida contra uma lista pública de senhas vazadas, que recebe só os cinco
      primeiros caracteres de um resumo dela, sem e-mail; o acesso de um aparelho pode ser revogado;
      as cópias de segurança são cifradas, com a chave fora do servidor; os registros de segurança duram
      sete dias, salvo o trecho do período de um incidente, guardado cifrado até ele se encerrar ou, se
      comunicado à Autoridade Nacional de Proteção de Dados, até o fim do processo nela; os registros de
      acesso que a lei manda guardar, com o instante, o endereço IP e a porta de origem de cada uso,
      duram seis meses e só saem por ordem judicial; nenhum dos dois guarda nome, contato nem e-mail; o
      servidor recebe as atualizações de segurança
      sozinho e só aceita acesso administrativo por chave.</p>

    <h3>Incidente de segurança</h3>
    <p>Se um incidente de segurança alcançar dado pessoal da Conta, o ECRX Caixa avisa o
      administrador por e-mail em até dois dias úteis de quando souber, com o que já se sabe: o que
      aconteceu, que dados e que pessoas foram alcançados, os riscos, as medidas tomadas e o que a
      Conta pode fazer. E apoia a Conta na comunicação que caiba a ela fazer.</p>

    <h3>Pedidos dos titulares</h3>
    <p>Os Clientes e funcionários pedem à Conta o que quiserem sobre os próprios dados. No
      aplicativo, o administrador remove os dados de um Cliente sem saldo devedor nem comanda aberta
      e, ao inativar um usuário, apaga o acesso dele e, a pedido, o nome. Um pedido sobre dados da
      Conta que chegar ao ECRX Caixa é encaminhado a ela.</p>

    <h3>Deveres da Conta</h3>
    <p>A Conta informa os seus Clientes e funcionários sobre o uso dos dados deles e responde pelo que
      registra no sistema. Cuida dos acessos, com cada pessoa no próprio usuário, senhas que só ela
      conheça e a inativação de quem sai, e dos aparelhos em que se entra, que guardam dados para
      trabalhar sem rede. Os campos de texto livre, como o motivo de uma sangria, de um suprimento ou
      de um ajuste de estoque e o nome e os atributos de um produto, não são lugar de dado pessoal; e
      nenhum campo é lugar de dado sensível, como saúde, religião ou origem racial, nem de documento
      pessoal.</p>

    <h3>Fim do contrato</h3>
    <p>No fim do contrato, a pedido da Conta, na desistência dos sete dias ou depois de noventa dias em
      só leitura, os dados da Conta seguem o que está em Encerramento: apagados em até quinze dias, sem
      exportação, com as cópias expirando nos prazos delas.</p>

    {/* A impressão mostra só o texto: nem este botão, nem o aceite, nem o caminho de volta. */}
    <div className="documento__acoes">
      <p><button className="botao botao--secundario" type="button" onClick={() => window.print()}>
        Imprimir ou salvar
      </button></p>
      {fim}
    </div>
  </main>
}

function mostrarData(dia: string): string {
  const [ano, mes, data] = dia.split('-')
  return `${data}/${mes}/${ano}`
}

function mensagemDe(falha: unknown): string {
  if (falha instanceof SemConexao) return 'Sem conexão. Aceitar os termos precisa de rede.'
  if (falha instanceof ErroDaApi) {
    if (falha.status === 401) return 'A sessão foi encerrada. Entre de novo.'
    return falha.detalhe ?? falha.titulo
  }
  return 'Não foi possível concluir. Tente de novo.'
}
