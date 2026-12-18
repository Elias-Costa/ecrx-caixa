import { Link } from 'react-router'
import { empresaQueOferece } from '../identificacao'
import { LinkDoEmail, LinkDoWhatsApp } from './CanalDeAtendimento'
import { VERSAO_DO_AVISO } from './versaoDosTermos'
import { VoltarDaPaginaPublica } from './VoltarDaPaginaPublica'

/**
 * O aviso de privacidade: quem trata cada dado, para quê, com que base, onde fica e por quanto
 * tempo, com quem é compartilhado e como pedir cada direito do art. 18 da LGPD. Público, se lê antes
 * de entrar, pela tela de login, e de dentro do aplicativo, pelo rodapé.
 *
 * Os canais são dois, e a divisão é pelo dado: o pedido que pode trazer dado de Cliente ou de funcionário
 * vai só ao e-mail, guardado no Brasil; o WhatsApp, que pode tratar a mensagem fora do país, fica com o que
 * é do próprio administrador.
 */
export function TelaDePrivacidade() {
  return <main className="cadastro">
    <h1>Aviso de privacidade</h1>
    <p className="cadastro__apoio">Versão de {mostrarData(VERSAO_DO_AVISO)}. Diz como o ECRX Caixa trata os dados
      pessoais de quem usa o sistema e de quem aparece nele, conforme a Lei Geral de Proteção de Dados
      (LGPD).</p>

    <h2>Quem trata os dados</h2>
    <p>O ECRX Caixa é um sistema de caixa e vendas para pequenos negócios, oferecido
      por {empresaQueOferece()}. Cada negócio que o usa é uma Conta, com um administrador, que cadastra
      os outros usuários, e com operadores, que vendem e cuidam do caixa.</p>
    <p>A Conta decide sobre os dados dos seus Clientes e funcionários: é a controladora deles. Ela
      informa essas pessoas sobre o uso dos dados e responde aos pedidos delas. O ECRX Caixa trata
      esses dados em nome da Conta, como operador, só conforme as instruções dos termos de uso: mantém
      a segurança e o sigilo deles e avisa a Conta, em até dois dias úteis, de um incidente de
      segurança que alcance dado dela.</p>
    <p>O ECRX Caixa decide, como controlador, sobre o cadastro da Conta e do seu administrador, que
      existe para executar o contrato, sobre o atendimento e o contato comercial e sobre os registros de
      segurança e de acesso descritos abaixo.</p>

    <h2>Contato</h2>
    <p>Os pedidos sobre dados pessoais, o pedido de encerramento da Conta e as comunicações da
      Autoridade Nacional de Proteção de Dados (ANPD) vão ao e-mail de atendimento do ECRX
      Caixa, <LinkDoEmail />, num provedor que guarda as mensagens no Brasil. O ECRX Caixa não indica
      encarregado, como a ANPD permite ao agente de pequeno porte: esse e-mail faz esse papel.</p>
    <p>As dúvidas de uso, o pedido de plano e o administrador que esqueceu a senha são atendidos
      pelo <LinkDoWhatsApp />. A desistência nos sete dias depois do primeiro pagamento vale por ele ou pelo
      e-mail. O WhatsApp pode tratar as mensagens fora do Brasil: não mande por ele dado de Cliente nem de
      funcionário.</p>

    <h2>Dados, para que servem e com que base</h2>
    <p>Nos dados que a Conta registra, a base legal é escolhida por ela, que é a controladora deles. No
      cadastro da Conta e do administrador, a base é a execução do contrato.</p>
    <ul>
      <li><strong>Clientes:</strong> nome e contato opcional, para vincular à venda, vender fiado e
        emitir comprovante. Enquanto houver dívida, o Cliente devedor é mantido pela proteção do
        crédito.</li>
      <li><strong>Funcionários:</strong> nome e perfil, para registrar quem operou cada venda e cada
        caixa; e-mail de acesso e senha, guardada só como um resumo protegido, para entrar no
        sistema.</li>
      <li><strong>Administrador e Conta:</strong> nome e tipo do negócio, plano e vencimento; nome,
        e-mail de acesso e senha do administrador e se ele recebe cada resumo por e-mail; o aceite dos
        termos e os pedidos de plano, para executar o contrato. O e-mail de cada administrador ativo
        também recebe o resumo de cada caixa fechado e, na segunda-feira, o da semana que terminou, com
        valores, nomes de produto e o total do fiado em aberto, sem nome de pessoa; quem não quiser
        recebê-los desliga em Minha conta. O envio do resumo da semana a cada administrador fica
        registrado, para o mesmo e-mail não ir duas vezes.</li>
      <li><strong>Pix:</strong> a chave Pix da Conta, que pode ser o CPF, o telefone ou o e-mail do
        dono, e a cidade do recebedor, que o aparelho põe, com o nome do negócio, no QR do Pix manual,
        à vista de cada cliente que paga; e o código copia e cola de cada cobrança do Pix integrado,
        para cobrar e conferir o pagamento. A chave aleatória do banco não identifica o dono.</li>
      <li><strong>Envio do aparelho:</strong> uma cópia do que o aparelho registrou sem rede, inclusive
        nome e contato de Cliente, para que um envio repetido não repita o efeito e para o administrador
        revisar o que foi recusado. A cópia do Cliente é esvaziada a cada edição e na remoção dele.</li>
      <li><strong>Histórico do negócio:</strong> vendas, caixa e estoque guardam quem operou e o
        Cliente vinculado. Os campos de texto livre, como o motivo de uma sangria, não são lugar de dado
        pessoal.</li>
      <li><strong>Atendimento:</strong> os pedidos ao e-mail e as respostas, para atender os direitos
        abaixo, por obrigação legal; as mensagens do administrador pelo WhatsApp, com o nome e o número
        dele, pelo contrato; o extrato do banco que recebe a mensalidade, com o nome e o documento de quem
        paga, para conferir o Pix do plano; e o comprovante de cada devolução por Pix, com o nome e a
        chave de quem recebe, os dois guardados pela obrigação fiscal. O que foi pedido e respondido é
        guardado como prova, para a defesa em processo judicial, administrativo ou arbitral.</li>
      <li><strong>Contato comercial:</strong> o nome, o negócio, o número e a conversa pelo WhatsApp de
        quem deu o contato para conhecer o ECRX Caixa e ainda não é cliente, para continuar essa conversa,
        com base no legítimo interesse. Quem pedir para não receber mensagem sai na hora, e o número é
        apagado.</li>
    </ul>
    <p>O sistema não pede dado sensível, como saúde, religião ou origem racial, nem documento pessoal
      além da chave Pix.</p>

    <h2>Registros de segurança</h2>
    <p>Para proteger o serviço, que todas as Contas dividem, o ECRX Caixa registra, como controlador
      e com base no seu legítimo interesse, os eventos de segurança: o login certo e o recusado, a
      recusa de acesso, a revogação de acesso, as ações do administrador sobre a Conta e o erro
      inesperado do servidor. Cada registro leva o endereço IP de origem, a identificação da Conta, do
      usuário e do alvo, o motivo numa categoria fixa e, na recusa e no erro, o caminho pedido, sem os
      parâmetros. Não leva nome, e-mail, contato, senha nem a chave de acesso.</p>
    <p>Servem para perceber e conter tentativas de adivinhar senhas, o uso de um acesso já revogado,
      uma ação do administrador vinda de origem estranha e uma enxurrada de avisos falsos de pagamento,
      e para achar a causa de um erro. Duram sete dias, ficam no servidor, no Brasil, fora das cópias de segurança, e só quem mantém o
      ECRX Caixa os lê. A Conta não os lê, e eles não servem para acompanhar o trabalho de
      ninguém.</p>
    <p>Para conter tentativas em série no login, a aplicação guarda na memória, por quinze minutos, a
      origem e um resumo do e-mail tentado, e recusa por esse tempo quem insiste.</p>
    <p>Num incidente de segurança, o trecho desses registros no período do incidente é guardado
      cifrado fora do servidor, no Brasil, até o incidente ser encerrado ou, se comunicado à ANPD, até
      o fim do processo nela. Todo incidente, comunicado ou não, fica registrado por cinco anos, por
      obrigação regulatória.</p>
    <p>Você pode se opor a esse tratamento pelo e-mail de atendimento. O pedido é respondido em até
      quinze dias, considerando que o registro só protege as Contas se valer para todo acesso.</p>
    <p><strong>Registros de acesso.</strong> A lei (Marco Civil da Internet, art. 15) manda o ECRX Caixa
      guardar, por seis meses, o registro de cada uso do aplicativo: o instante, a identificação da Conta
      e do usuário, o endereço IP e a porta de origem, sem nome, e-mail nem contato. A base é o cumprimento
      dessa obrigação legal. Ficam no servidor, no Brasil, sob sigilo e fora das cópias de segurança, e só
      são entregues por ordem judicial. O encerramento da Conta não os apaga antes dos seis meses.</p>

    <h2>Onde ficam e por quanto tempo</h2>
    <p>O servidor, com o aplicativo e o banco de dados, e as cópias de segurança, cifradas, ficam no
      Brasil.</p>
    <ul>
      <li><strong>Cadastro e histórico:</strong> enquanto a Conta existir. A Conta que passa noventa dias
        em só leitura, sem pagar e sem pedir o encerramento, é encerrada como a pedido. O Cliente removido passa a
        “Cliente removido”, sem contato, e as vendas antigas continuam válidas. O usuário inativado
        continua no histórico, com o nome, que a pedido também é removido; a credencial dele, com o
        e-mail e a senha, é apagada na inativação. Se o registro das remoções estiver fora do ar, o
        acesso termina mesmo assim, e a credencial fica até o administrador concluir a inativação,
        quando o registro voltar.</li>
      <li><strong>Cópias de segurança:</strong> as de hora em hora expiram em três dias e as diárias em
        trinta, mais até um dia para o armazenamento apagar o que expirou. Não são editadas: depois de
        uma restauração, as remoções feitas depois da cópia são reaplicadas antes de liberar o
        acesso.</li>
      <li><strong>Registro das remoções:</strong> a identificação da Conta, do que foi removido, do
        momento e de quem pediu, sem nome nem contato, por quarenta e cinco dias, para reaplicar a
        remoção numa restauração.</li>
      <li><strong>Registros de segurança:</strong> sete dias, como acima.</li>
      <li><strong>Registros de acesso:</strong> seis meses, por obrigação legal, como acima.</li>
      <li><strong>Sessão no navegador:</strong> o acesso e a identificação de quem entrou ficam até
        Sair.</li>
      <li><strong>No aparelho:</strong> o aplicativo guarda no aparelho em que se entra o que precisa
        para trabalhar sem rede: o cadastro de produtos e de Clientes, com nome e contato, as vendas e o
        caixa lidos do servidor, a chave Pix e a cidade do QR do Pix manual, o que foi registrado sem
        rede até ser enviado e a marca de quem já viu os primeiros passos. A câmera, no aparelho que
        tem uma, só abre quando a pessoa toca no ícone de código de barras: o código é lido no próprio
        aparelho, a câmera fecha ao ler, ao falhar e quando a janela dela fecha, e nenhuma imagem é
        guardada nem enviada. Sair não apaga esses dados. Para apagá-los, use Apagar os dados deste aparelho na tela de entrada, depois de entrar
        com rede e esperar o envio do que foi registrado sem rede, que se perde se ainda não tiver
        chegado ao servidor; ou limpe os dados do site nas configurações do navegador. Faça isso antes
        de se desfazer de um aparelho, no aparelho de quem foi inativado e em cada aparelho da Conta
        encerrada: o ECRX Caixa não alcança o aparelho.</li>
      <li><strong>Depois do encerramento:</strong> todos os registros da Conta no banco e os segredos
        dela no servidor são apagados em até quinze dias do pedido, do fim do período pago, quando o
        pedido chega com um mês pago em curso, ou do fim dos noventa dias em só leitura. As cópias de
        segurança feitas antes guardam a Conta até expirarem, por até mais trinta e um dias, e uma
        restauração reaplica o encerramento, sem trazer a Conta de volta.</li>
      <li><strong>Atendimento:</strong> os pedidos ao e-mail e as respostas ficam cinco anos depois da
        resposta; o pedido de encerramento e a prova de que foi cumprido, cinco anos depois do
        encerramento; as mensagens do administrador pelo WhatsApp, no aparelho do atendimento, sem cópia em
        nuvem, enquanto a Conta existir, e depois no e-mail de atendimento, por cinco anos; a cópia do
        extrato e o comprovante de cada devolução, pelo prazo fiscal.</li>
      <li><strong>Contato comercial:</strong> seis meses depois do último contato com quem não criou Conta,
        ou até a pessoa pedir para sair.</li>
    </ul>

    <h2>Com quem é compartilhado</h2>
    <ul>
      <li><strong>HostGator</strong>, que hospeda o servidor no Brasil e por isso guarda tudo o que está
        nele.</li>
      <li><strong>Amazon Web Services</strong>, que guarda no Brasil as cópias de segurança, cifradas
        com uma chave que fica fora do servidor, e o registro das remoções, e envia do Brasil os
        resumos ao e-mail do administrador.</li>
      <li><strong>Efí</strong> ou <strong>Inter</strong>, a instituição que a própria Conta contratou
        para a cobrança Pix integrada: em cada cobrança, o ECRX Caixa manda a ela só o valor, a chave
        Pix e a validade.</li>
      <li><strong>O provedor do e-mail de atendimento</strong>, que guarda as mensagens no Brasil.</li>
      <li><strong>WhatsApp</strong>, que leva as mensagens do administrador e do contato comercial e pode
        tratá-las nos Estados Unidos e em outros países, pelas cláusulas-padrão da ANPD que os termos dele
        adotam: só o nome, o número e a conversa, nunca os dados que a Conta registra no sistema.</li>
      <li><strong>O banco que recebe a mensalidade</strong>, que guarda o próprio extrato e faz as
        devoluções.</li>
      <li><strong>Quem a lei autoriza a pedir</strong>, como numa ordem judicial: só o que o pedido
        alcança. Os registros de acesso só saem por ordem judicial.</li>
    </ul>
    <p>Os dados não são vendidos nem usados em publicidade, e o ECRX Caixa não entra em contato com
      os Clientes da Conta. Fora as mensagens pelo WhatsApp, nenhum dado pessoal sai do Brasil pelo ECRX
      Caixa; o que a Conta compartilha pelo aparelho, como um comprovante, sai pelo
      aplicativo que ela escolher. A troca de um fornecedor que guarde dados da Conta vem numa versão
      nova dos termos de uso.</p>

    <h2>Seus direitos</h2>
    <p>A LGPD, no art. 18, garante a quem tem dados tratados: a confirmação de que há tratamento; o
      acesso aos dados; a correção; a anonimização, o bloqueio ou a eliminação do que for
      desnecessário, excessivo ou tratado fora da lei; a portabilidade; a eliminação do que foi tratado
      com consentimento; a informação sobre com quem os dados são compartilhados; a informação sobre a
      possibilidade de não consentir; e a revogação do consentimento. Também garante a oposição a um
      tratamento e a petição à ANPD.</p>
    <p><strong>A quem pedir.</strong> Cliente ou funcionário de um negócio pede à própria Conta, que
      decide sobre os seus dados. O pedido que chegar ao ECRX Caixa é encaminhado à Conta, e você
      recebe resposta, em até dois dias úteis. O administrador, sobre o próprio cadastro e o da Conta,
      quem aparece nos registros de segurança e quem deu o contato comercial pedem ao ECRX Caixa pelo
      e-mail de atendimento, com resposta em até quinze dias do pedido.</p>
    <ul>
      <li><strong>Confirmação e acesso:</strong> cada usuário vê o próprio nome, e-mail e perfil na tela
        Minha conta, e o administrador vê a Conta em Configuração e em Plano. O administrador que pedir ao
        ECRX Caixa recebe a declaração completa dos seus dados, de onde vieram, para que servem e
        por quanto tempo ficam, no e-mail de acesso, depois de confirmada a identidade de quem
        pede.</li>
      <li><strong>Correção:</strong> o administrador corrige o nome de cada usuário e o do negócio;
        cada usuário troca o próprio e-mail na tela Minha conta; o Cliente é corrigido pela Conta, na edição
        do cadastro.</li>
      <li><strong>Anonimização, bloqueio e eliminação:</strong> o administrador remove os dados de um
        Cliente sem saldo devedor nem comanda aberta; ao inativar um usuário, apaga o acesso dele e, a
        pedido, o nome; e pode pedir o encerramento da Conta, que apaga tudo em até quinze dias do pedido
        ou, com um mês pago em curso, do fim dele.</li>
      <li><strong>Portabilidade:</strong> não há exportação dos dados enquanto a ANPD não regulamentar
        esse direito; os relatórios e comprovantes do aplicativo ficam à disposição para a Conta
        guardar o que quiser.</li>
      <li><strong>Compartilhamento:</strong> está na seção Com quem é compartilhado.</li>
      <li><strong>Consentimento:</strong> nenhum tratamento do sistema se baseia em consentimento; por
        isso não há consentimento a negar ou revogar.</li>
      <li><strong>Oposição:</strong> aos registros de segurança, como descrito na seção deles, e ao contato
        comercial, que para na hora, pelo WhatsApp ou pelo e-mail.</li>
      <li><strong>ANPD:</strong> quem tiver um pedido não atendido pode peticionar à ANPD.</li>
    </ul>

    <h2>Versões e termos</h2>
    <p>A data no topo muda a cada versão deste aviso. Os <Link to="/termos">termos de uso</Link>, com
      o anexo de tratamento de dados, dizem o que o ECRX Caixa faz com os dados que a Conta registra
      e o que não faz.</p>

    <VoltarDaPaginaPublica />
  </main>
}

function mostrarData(dia: string): string {
  const [ano, mes, data] = dia.split('-')
  return `${data}/${mes}/${ano}`
}
