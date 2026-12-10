package br.com.caixasimples.contas.web;

import br.com.caixasimples.contas.RecursoDoPlano;
import br.com.caixasimples.contas.application.AutenticacaoService;
import br.com.caixasimples.contas.application.AutenticacaoService.Identidade;
import br.com.caixasimples.contas.application.AutenticacaoService.MeusDados;
import br.com.caixasimples.contas.application.ContaSuspensaException;
import br.com.caixasimples.contas.application.EmailJaCadastradoException;
import br.com.caixasimples.contas.internal.CredenciaisInvalidasException;
import br.com.caixasimples.contas.internal.PortaDeOrigem;
import br.com.caixasimples.contas.internal.SenhaRecusadaException;
import br.com.caixasimples.shared.EventoDeSeguranca;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Entrada HTTP da autenticação. Rotas sob {@code /api}, sem versão no caminho.
 *
 * <p>É o molde dos controllers do projeto: pedido e resposta são records aninhados, o corpo do
 * pedido é validado com {@code @Valid} (campo em branco vira 400 antes de chegar ao caso de uso),
 * o controller só traduz e delega, e a exceção que só este módulo lança é traduzida aqui mesmo.
 * O que é transversal, como a recusa por perfil virar 403, fica no tratador de {@code shared}.
 *
 * <p>A troca de senha e a de e-mail, a recusa delas, a saída de todos os aparelhos e a escolha de
 * cada resumo por e-mail vão ao log como evento de segurança, com a origem, que só a borda HTTP
 * conhece. O login é registrado no caso de uso, o único que sabe o motivo da recusa. A senha atual
 * errada e a contenção das tentativas são traduzidas pelo tratador do módulo, porque a troca da chave
 * Pix, em outro controller, também as lança.
 */
@RestController
@RequestMapping("/api/auth")
class AutenticacaoController {

    private final AutenticacaoService autenticacao;

    AutenticacaoController(AutenticacaoService autenticacao) {
        this.autenticacao = autenticacao;
    }

    /**
     * A origem é o endereço que o servidor já leu da direita da cadeia de proxies confiáveis, antes
     * do Spring: o que o cliente escreve à esquerda do cabeçalho nunca chega aqui. A porta de origem,
     * que o login certo leva ao registro de acesso, segue a mesma confiança.
     */
    @PostMapping("/login")
    RespostaDeLogin login(@Valid @RequestBody PedidoDeLogin pedido, HttpServletRequest requisicao) {
        return new RespostaDeLogin(autenticacao.entrar(pedido.email(), pedido.senha(),
                requisicao.getRemoteAddr(), PortaDeOrigem.da(requisicao)));
    }

    /**
     * Troca a senha de quem está autenticado e derruba os outros aparelhos dele.
     *
     * <p>O token novo deste aparelho vem no corpo, como no login. O que o filtro de renovação pôs no
     * cabeçalho foi emitido antes da troca, com a versão de acesso anterior, e já não vale.
     */
    @PostMapping("/senha")
    RespostaDeTrocaDeSenha trocarSenha(@Valid @RequestBody PedidoDeTrocaDeSenha pedido,
            HttpServletRequest requisicao) {
        String token = autenticacao.trocarSenha(pedido.senhaAtual(), pedido.senhaNova(),
                requisicao.getRemoteAddr());
        EventoDeSeguranca.de("senha.trocada")
                .doContexto()
                .daOrigem(requisicao.getRemoteAddr())
                .registrar();
        return new RespostaDeTrocaDeSenha(token);
    }

    /**
     * Troca o e-mail de entrada de quem está autenticado. Os tokens seguem, porque não levam o
     * e-mail; o evento vai ao log só quando o e-mail mudou, e nunca com ele.
     */
    @PostMapping("/email")
    ResponseEntity<Void> trocarEmail(@Valid @RequestBody PedidoDeTrocaDeEmail pedido,
            HttpServletRequest requisicao) {
        boolean trocou = autenticacao.trocarEmail(pedido.senhaAtual(), pedido.emailNovo(),
                requisicao.getRemoteAddr());
        if (trocou) {
            EventoDeSeguranca.de("email.trocado")
                    .doContexto()
                    .daOrigem(requisicao.getRemoteAddr())
                    .registrar();
        }
        return ResponseEntity.noContent().build();
    }

    /**
     * O cadastro de quem está autenticado: nome, e-mail de entrada e perfil, e, do administrador, se
     * ele recebe cada resumo por e-mail.
     */
    @GetMapping("/meus-dados")
    RespostaDeMeusDados meusDados() {
        MeusDados dados = autenticacao.meusDados();
        return new RespostaDeMeusDados(dados.nome(), dados.email(), dados.perfil().name(),
                dados.recebeResumo(), dados.recebeResumoSemanal());
    }

    /**
     * Liga ou desliga o resumo de cada caixa fechado por e-mail, só para o administrador
     * autenticado. Vai ao log como evento de segurança, com o valor novo: desligar o resumo é o que
     * um token furtado faria para o dono não ver o fechamento.
     */
    @PutMapping("/resumo-por-email")
    ResponseEntity<Void> definirResumoPorEmail(@Valid @RequestBody PedidoDoResumo pedido,
            HttpServletRequest requisicao) {
        autenticacao.definirResumoPorEmail(pedido.receber());
        EventoDeSeguranca.de("resumo_por_email.definido")
                .doContexto()
                .com("receber", pedido.receber())
                .daOrigem(requisicao.getRemoteAddr())
                .registrar();
        return ResponseEntity.noContent().build();
    }

    /**
     * Liga ou desliga o resumo da semana por e-mail, só para o administrador autenticado e sem mexer
     * no do caixa. Rota à parte, e não um campo a mais na de cima, para o aparelho que já usa aquela
     * continuar dizendo com ela só o que dizia. Vai ao log pelo mesmo motivo.
     */
    @PutMapping("/resumo-semanal-por-email")
    ResponseEntity<Void> definirResumoSemanalPorEmail(@Valid @RequestBody PedidoDoResumo pedido,
            HttpServletRequest requisicao) {
        autenticacao.definirResumoSemanalPorEmail(pedido.receber());
        EventoDeSeguranca.de("resumo_semanal_por_email.definido")
                .doContexto()
                .com("receber", pedido.receber())
                .daOrigem(requisicao.getRemoteAddr())
                .registrar();
        return ResponseEntity.noContent().build();
    }

    /** Derruba todos os aparelhos de quem está autenticado, inclusive este. */
    @PostMapping("/sair-de-todos")
    ResponseEntity<Void> sairDeTodos(HttpServletRequest requisicao) {
        autenticacao.sairDeTodosOsAparelhos();
        EventoDeSeguranca.de("acessos.revogados")
                .doContexto()
                .daOrigem(requisicao.getRemoteAddr())
                .registrar();
        return ResponseEntity.noContent().build();
    }

    /**
     * Quem está autenticado agora, e em que negócio.
     *
     * <p>É o que o aplicativo mostra no cabeçalho de toda tela, e é também o endpoint protegido
     * pelo qual se verifica, por HTTP, que requisição sem token é recusada, que o tenant do
     * contexto vem do claim, não do pedido, e que o perfil é o do banco, não o do claim, de modo
     * que um usuário inativado deixa de entrar na requisição seguinte.
     */
    @GetMapping("/eu")
    RespostaDeIdentidade eu() {
        Identidade identidade = autenticacao.identidade();
        return new RespostaDeIdentidade(
                identidade.usuarioId(),
                identidade.nome(),
                identidade.perfil().name(),
                identidade.contaId(),
                identidade.nomeNegocio(),
                identidade.tipoNegocio(),
                identidade.estoqueHabilitado(),
                identidade.nsuObrigatorio(),
                identidade.plano().name(),
                identidade.situacaoDoPlano().name(),
                identidade.vencimentoDoPlano(),
                identidade.inicioDaSuspensao(),
                identidade.recursos().stream().map(RecursoDoPlano::name).toList(),
                identidade.senhaProvisoria(),
                identidade.termosPendentes(),
                identidade.chavePix(),
                identidade.cidadePix(),
                identidade.pixIntegrado(),
                identidade.emTeste());
    }

    /**
     * Login recusado vira 401 sem corpo detalhado. A mensagem é sempre a mesma, e o motivo real não
     * viaja para o cliente.
     */
    @ExceptionHandler(CredenciaisInvalidasException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    void credenciaisInvalidas() {
        // sem corpo de propósito
    }

    /**
     * A senha certa de uma Conta com o acesso suspenso responde 403 com a mensagem, que a tela de
     * entrada mostra. A recusa já foi ao log pelo caso de uso, como as outras do login.
     */
    @ExceptionHandler(ContaSuspensaException.class)
    ProblemDetail contaSuspensa(ContaSuspensaException excecao) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, excecao.getMessage());
    }

    @ExceptionHandler(SenhaRecusadaException.class)
    ProblemDetail senhaRecusada(SenhaRecusadaException excecao) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, excecao.getMessage());
    }

    /** O e-mail novo já entra em outra credencial, desta ou de outra Conta, como na criação. */
    @ExceptionHandler(EmailJaCadastradoException.class)
    ProblemDetail emailJaCadastrado(EmailJaCadastradoException excecao) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, excecao.getMessage());
    }

    record PedidoDeLogin(@NotBlank String email, @NotBlank String senha) {
    }

    record RespostaDeLogin(String token) {
    }

    record PedidoDeTrocaDeSenha(@NotBlank String senhaAtual, @NotBlank String senhaNova) {
    }

    record RespostaDeTrocaDeSenha(String token) {
    }

    record PedidoDeTrocaDeEmail(@NotBlank String senhaAtual, @NotBlank @Email String emailNovo) {
    }

    /**
     * @param recebeResumo        só do administrador, sobre o resumo de cada caixa fechado; omitido no
     *                            JSON para o operador, e o aparelho antigo não lê
     * @param recebeResumoSemanal o mesmo, sobre o resumo da semana
     */
    record RespostaDeMeusDados(String nome, String email, String perfil, Boolean recebeResumo,
            Boolean recebeResumoSemanal) {
    }

    record PedidoDoResumo(@NotNull Boolean receber) {
    }

    /**
     * @param tipoNegocio       omitido no JSON quando a conta não tem tipo
     * @param vencimentoDoPlano o fim do teste ou do último período pago
     * @param inicioDaSuspensao o primeiro dia em só leitura se o pagamento não chegar, no campo com
     *                          o nome que o aparelho antigo já lê
     * @param senhaProvisoria   verdadeiro enquanto a senha for a que outra pessoa escolheu
     * @param termosPendentes   verdadeiro enquanto a Conta não aceitou a versão vigente dos termos
     * @param chavePix          omitida enquanto a Conta não tem chave; o aparelho antigo não lê
     * @param cidadePix         omitida junto com a chave
     * @param pixIntegrado      verdadeiro quando a Conta pode cobrar pelo Pix integrado hoje; o
     *                          aparelho antigo não lê e continua oferecendo a cobrança, que o
     *                          servidor recusa no só leitura
     * @param emTeste           verdadeiro enquanto nenhum período foi pago; o aparelho antigo não
     *                          lê e mostra o teste como o plano em dia
     */
    record RespostaDeIdentidade(UUID usuarioId, String nome, String perfil, UUID contaId,
            String nomeNegocio, String tipoNegocio, boolean estoqueHabilitado,
            boolean nsuObrigatorio, String plano, String situacaoDoPlano,
            LocalDate vencimentoDoPlano, LocalDate inicioDaSuspensao, List<String> recursos,
            boolean senhaProvisoria, boolean termosPendentes, String chavePix, String cidadePix,
            boolean pixIntegrado, boolean emTeste) {
    }
}
