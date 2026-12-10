package br.com.caixasimples.relatorios.internal;

import static br.com.caixasimples.relatorios.internal.SesFalso.assunto;
import static br.com.caixasimples.relatorios.internal.SesFalso.corpo;
import static org.assertj.core.api.Assertions.assertThat;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.cadastro.TipoProduto;
import br.com.caixasimples.cadastro.application.ProdutoService;
import br.com.caixasimples.cadastro.application.ProdutoService.DadosDoProduto;
import br.com.caixasimples.cadastro.internal.ClienteService;
import br.com.caixasimples.cadastro.internal.ClienteService.DadosDoCliente;
import br.com.caixasimples.caixa.application.SessaoCaixaService;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.UsuarioCriado;
import br.com.caixasimples.contas.application.AutenticacaoService;
import br.com.caixasimples.contas.application.UsuarioService;
import br.com.caixasimples.contas.internal.Conta;
import br.com.caixasimples.contas.internal.ContaRepository;
import br.com.caixasimples.estoque.application.EstoqueService;
import br.com.caixasimples.pagamentos.FormaPagamento;
import br.com.caixasimples.pagamentos.StatusPagamento;
import br.com.caixasimples.shared.FusoDeReferencia;
import br.com.caixasimples.shared.Money;
import br.com.caixasimples.shared.Perfil;
import br.com.caixasimples.shared.TenantContext;
import br.com.caixasimples.vendas.CriadorDeVendaDeTeste;
import br.com.caixasimples.vendas.CriadorDeVendaDeTeste.ItemDeTeste;
import br.com.caixasimples.vendas.StatusVenda;
import br.com.caixasimples.vendas.application.VendaService;
import br.com.caixasimples.vendas.domain.ItemVenda;
import br.com.caixasimples.vendas.domain.Pagamento;
import br.com.caixasimples.vendas.domain.Recebimento;
import br.com.caixasimples.vendas.domain.Venda;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.test.context.TestPropertySource;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

/**
 * O resumo da semana por e-mail, de ponta a ponta: a volta que percorre as Contas, as consultas contra
 * o Postgres real, a tabela de quem já recebeu e o texto que sai, com o SES trocado por um falso.
 *
 * <p>A volta passa por todas as Contas do banco, inclusive as dos outros testes. Cada teste usa uma
 * semana só dele, meses depois da do anterior, e as Contas dos outros, sem venda nela, não mandam nada.
 */
@TestPropertySource(properties = "ecrx-caixa.resumo.remetente=" + SesFalso.REMETENTE)
@Import(SesFalso.NoContexto.class)
@ExtendWith(OutputCaptureExtension.class)
class ResumoSemanalTest extends TesteDeIntegracao {

    private static final String SENHA_DE_TESTE = "uma senha longa de teste";

    private static final LocalDate PRIMEIRA_SEGUNDA = LocalDate.of(2031, 1, 6);

    private static final AtomicInteger TESTES = new AtomicInteger();

    private final SemanaResumida semana = new SemanaResumida(
            PRIMEIRA_SEGUNDA.plusWeeks(20L * TESTES.getAndIncrement()));

    @Autowired private SesFalso ses;
    @Autowired private VoltaDoResumoSemanal volta;
    @Autowired private EnvioDoResumoSemanalRepository envios;
    @Autowired private CriadorDeContaDeTeste criador;
    @Autowired private CriadorDeVendaDeTeste vendas;
    @Autowired private VendaService vendaService;
    @Autowired private SessaoCaixaService caixas;
    @Autowired private ProdutoService produtos;
    @Autowired private ClienteService clientes;
    @Autowired private EstoqueService estoque;
    @Autowired private UsuarioService usuarios;
    @Autowired private AutenticacaoService autenticacao;
    @Autowired private ContaRepository contas;
    @Autowired private List<ScheduledTaskHolder> agendamentos;

    @BeforeEach
    void zerarOFalso() {
        ses.voltar();
        ses.limpar();
    }

    @AfterEach
    void limparContexto() {
        TenantContext.limpar();
        ses.voltar();
    }

    @Test
    @DisplayName("o resumo traz a semana ao lado da anterior, o melhor dia, o que parou, o estoque baixo e o fiado")
    void conteudoDaSemana() {
        // Uma semana fixa, antes das sorteadas pelos outros testes, para o texto ser escrito por extenso.
        SemanaResumida fixa = new SemanaResumida(LocalDate.of(2030, 6, 3));
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA_DE_TESTE);
        criador.habilitarEstoque(conta.contaId());
        Balcao balcao = abrirBalcao(conta);
        UUID cafe = produto(conta, "Café coado", "un");
        UUID bolo = produto(conta, "Bolo de fubá", "un");
        UUID suco = produto(conta, "Suco de laranja", "un");
        UUID queijo = produto(conta, "Queijo minas", "kg");
        UUID agua = produto(conta, "Água mineral", "un");
        conta.comoUsuario(() -> {
            estoque.registrarEntrada(cafe, new BigDecimal("50"), null);
            estoque.registrarEntrada(bolo, new BigDecimal("5"), null);
            estoque.registrarEntrada(suco, new BigDecimal("5"), null);
            estoque.registrarEntrada(queijo, new BigDecimal("0.350"), null);
            estoque.definirEstoqueMinimo(queijo, new BigDecimal("2"));
            estoque.definirEstoqueMinimo(agua, new BigDecimal("12"));
        });

        // Quatro semanas com bolo e suco; na última, mais onze cafés: R$ 70,00.
        for (int quantas = 1; quantas <= 4; quantas++) {
            balcao.vender(fixa.semanasAntes(quantas).segunda(), 9, item(bolo, "1", "9.00"),
                    item(suco, "1", "7.00"), item(cafe, "1", "4.50"));
        }
        balcao.vender(fixa.semanasAntes(1).domingo(), 20, item(cafe, "11", "4.50"));
        // Nesta, dois cafés no fiado, o sábado cheio e o fim da noite de domingo: R$ 86,00.
        balcao.venderFiado(fixa.segunda(), "Lia Fernandes", "9.00", "4.00");
        balcao.vender(fixa.segunda().plusDays(5), 11, item(cafe, "10", "4.50"),
                item(queijo, "0.350", "40.00"));
        balcao.vender(fixa.domingo(), 23, item(cafe, "4", "4.50"));
        // Fora da conta: a cancelada, a comanda aberta e a da segunda-feira do envio.
        balcao.cancelada(fixa.segunda().plusDays(2), item(cafe, "100", "4.50"));
        balcao.aberta(item(cafe, "100", "4.50"));
        balcao.vender(fixa.domingo().plusDays(1), 6, item(cafe, "100", "4.50"));

        volta.percorrerAsContas(segundaAs(fixa, 7));

        assertThat(ses.pedidos()).hasSize(1);
        SendEmailRequest pedido = ses.pedidos().getFirst();
        assertThat(pedido.fromEmailAddress()).isEqualTo(SesFalso.REMETENTE);
        assertThat(pedido.destination().toAddresses()).containsExactly(conta.email());
        assertThat(assunto(pedido))
                .isEqualTo("Resumo da semana de Cafeteria Aurora, de 03/06/2030 a 09/06/2030");
        assertThat(corpo(pedido)).isEqualTo("""
                Resumo da semana de Cafeteria Aurora

                De 03/06/2030 a 09/06/2030.

                Faturamento: R$ 86,00 em 3 vendas.
                Semana anterior: R$ 70,00. Subiu R$ 16,00 (23%).
                Melhor dia: sábado, 08/06/2030, R$ 59,00.

                Pararam de vender, depois de vender em cada uma das quatro semanas anteriores:
                - Bolo de fubá
                - Suco de laranja

                Estoque baixo hoje:
                - Água mineral: 0 un (mínimo 12 un)
                - Queijo minas: 0,35 kg (mínimo 2 kg)

                Fiado em aberto hoje: R$ 5,00, de 1 cliente.

                Este resumo vai para o administrador da Conta toda segunda-feira, se houve venda na \
                semana. Para deixar de recebê-lo, use Resumo por e-mail, em Minha conta, no \
                aplicativo. Este endereço não recebe respostas.
                """);
        assertThat(corpo(pedido)).doesNotContain("Lia", "Pessoa de");
    }

    @Test
    @DisplayName("a volta seguinte não manda de novo, e grava uma linha por administrador que recebeu")
    void naoMandaDuasVezes(CapturedOutput saida) {
        ContaCriada conta = contaComVendaNaSemana("Padaria Central");

        volta.percorrerAsContas(segundaAs(7));
        volta.percorrerAsContas(segundaAs(8));
        volta.percorrerAsContas(segundaAs(23));

        assertThat(ses.pedidos()).extracting(pedido -> pedido.destination().toAddresses())
                .containsExactly(List.of(conta.email()));
        assertThat(quemRecebeu(conta)).containsExactly(conta.usuarioId());
        assertThat(saida.getOut())
                .contains("resumo_semanal.enviado conta=" + conta.contaId() + " semana="
                        + semana.segunda() + " destinatarios=1")
                .containsPattern("resumo_semanal\\.volta semana=" + semana.segunda()
                        + " contas=\\d+ enviados=1 falhas=0")
                .containsPattern("resumo_semanal\\.volta semana=" + semana.segunda()
                        + " contas=\\d+ enviados=0 falhas=0")
                .doesNotContain(conta.email());
    }

    @Test
    @DisplayName("a falha de um administrador não para o outro, e a volta seguinte manda só a quem falta")
    void falhaDeUmNaoRepeteOOutro(CapturedOutput saida) {
        ContaCriada conta = contaComVendaNaSemana("Mercearia Boa Vista");
        String outroEmail = "segundo-" + UUID.randomUUID() + "@exemplo.test";
        UUID outro = conta.comoUsuario(() ->
                usuarios.criar("Segunda Administradora", Perfil.ADMIN, outroEmail, SENHA_DE_TESTE));
        ses.recusar(conta.email());

        volta.percorrerAsContas(segundaAs(7));

        assertThat(ses.pedidos()).extracting(pedido -> pedido.destination().toAddresses())
                .containsExactly(List.of(outroEmail));
        assertThat(quemRecebeu(conta)).containsExactly(outro);
        assertThat(saida.getOut())
                .containsPattern("WARN.*resumo_semanal\\.falhou conta=" + conta.contaId()
                        + " semana=" + semana.segunda() + " erro=java\\.lang\\.IllegalStateException")
                .doesNotContain(conta.email(), outroEmail);

        ses.voltar();
        volta.percorrerAsContas(segundaAs(8));
        volta.percorrerAsContas(segundaAs(9));

        assertThat(ses.pedidos()).extracting(pedido -> pedido.destination().toAddresses())
                .containsExactly(List.of(outroEmail), List.of(conta.email()));
        assertThat(quemRecebeu(conta)).containsExactlyInAnyOrder(outro, conta.usuarioId());
    }

    @Test
    @DisplayName("a falha de uma Conta não para as outras, e a da última volta vira linha de erro")
    void falhaDaUltimaVoltaEErro(CapturedOutput saida) {
        ContaCriada recusada = contaComVendaNaSemana("Empório do Bairro");
        ContaCriada outra = contaComVendaNaSemana("Mercado do Porto");
        ses.recusar(recusada.email());

        volta.percorrerAsContas(segundaAs(22));
        assertThat(saida.getOut()).doesNotContain("resumo_semanal.abandonado");

        volta.percorrerAsContas(segundaAs(23));

        assertThat(ses.pedidos()).extracting(pedido -> pedido.destination().toAddresses())
                .containsExactly(List.of(outra.email()));
        assertThat(quemRecebeu(recusada)).isEmpty();
        assertThat(saida.getOut())
                .containsPattern("ERROR.*resumo_semanal\\.abandonado conta=" + recusada.contaId()
                        + " semana=" + semana.segunda() + " erro=java\\.lang\\.IllegalStateException")
                // A pilha diz onde falhou, sem a mensagem do provedor, que traz o endereço.
                .contains("SesFalso.sendEmail")
                .doesNotContain(recusada.email());
    }

    @Test
    @DisplayName("fora da segunda-feira, ou antes das 7h dela, nada sai")
    void foraDaHoraNadaSai() {
        ContaCriada conta = contaComVendaNaSemana("Banca da Feira");
        Instant segundaDoEnvio = FusoDeReferencia.inicioDoDiaSeguinte(semana.domingo());

        volta.percorrerAsContas(segundaDoEnvio.minusSeconds(1));
        volta.percorrerAsContas(segundaDoEnvio);
        volta.percorrerAsContas(segundaAs(7).minusSeconds(1));
        volta.percorrerAsContas(segundaAs(24));

        assertThat(ses.pedidos()).isEmpty();
        assertThat(quemRecebeu(conta)).isEmpty();
    }

    @Test
    @DisplayName("a semana sem venda concluída não gera e-mail, mesmo com fiado e estoque baixo")
    void semanaSemVenda() {
        ContaCriada conta = criador.criar("Loja da Esquina", SENHA_DE_TESTE);
        criador.habilitarEstoque(conta.contaId());
        Balcao balcao = abrirBalcao(conta);
        UUID cafe = produto(conta, "Café coado", "un");
        balcao.venderFiado(semana.semanasAntes(1).segunda(), "Lia Fernandes", "20.00", null);
        balcao.vender(semana.domingo().plusDays(1), 8, item(cafe, "1", "4.50"));
        balcao.cancelada(semana.segunda(), item(cafe, "1", "4.50"));
        balcao.aberta(item(cafe, "1", "4.50"));

        volta.percorrerAsContas(segundaAs(7));

        assertThat(ses.pedidos()).isEmpty();
        assertThat(quemRecebeu(conta)).isEmpty();
    }

    @Test
    @DisplayName("recebe o ADMIN que não desligou o da semana; o OPERADOR e a Conta suspensa, nunca")
    void quemRecebe() {
        ContaCriada conta = contaComVendaNaSemana("Cafeteria do Cais");
        String outroEmail = "segundo-" + UUID.randomUUID() + "@exemplo.test";
        UUID outro = conta.comoUsuario(() -> {
            usuarios.criar("Atendente da Tarde", Perfil.OPERADOR,
                    "operador-" + UUID.randomUUID() + "@exemplo.test", SENHA_DE_TESTE);
            return usuarios.criar("Segundo Administrador", Perfil.ADMIN, outroEmail, SENHA_DE_TESTE);
        });
        // O dono desliga o da semana; o outro desliga só o do caixa, e continua recebendo este.
        conta.comoUsuario(() -> autenticacao.definirResumoSemanalPorEmail(false));
        new UsuarioCriado(conta.contaId(), outro, Perfil.ADMIN)
                .comoUsuario(() -> autenticacao.definirResumoPorEmail(false));

        ContaCriada suspensa = contaComVendaNaSemana("Salão Vizinho");
        Conta linha = contas.findById(suspensa.contaId().valor()).orElseThrow();
        linha.suspender(Instant.now());
        contas.save(linha);

        volta.percorrerAsContas(segundaAs(7));

        assertThat(ses.pedidos()).extracting(pedido -> pedido.destination().toAddresses())
                .containsExactly(List.of(outroEmail));

        // Quem liga durante a segunda-feira recebe na volta seguinte, porque ainda falta.
        conta.comoUsuario(() -> autenticacao.definirResumoSemanalPorEmail(true));
        volta.percorrerAsContas(segundaAs(10));
        assertThat(ses.pedidos()).extracting(pedido -> pedido.destination().toAddresses())
                .containsExactly(List.of(outroEmail), List.of(conta.email()));
    }

    @Test
    @DisplayName("a Conta só leitura recebe a última semana em que vendeu")
    void somenteLeituraRecebe() {
        ContaCriada conta = contaComVendaNaSemana("Loja do Centro");
        criador.deixarSomenteLeitura(conta.contaId());

        volta.percorrerAsContas(segundaAs(7));

        assertThat(ses.pedidos()).extracting(pedido -> pedido.destination().toAddresses())
                .containsExactly(List.of(conta.email()));
    }

    @Test
    @DisplayName("a comparação só aparece para quem já vendia na segunda-feira da semana anterior")
    void comparacaoPedeASemanaInteira() {
        SemanaResumida anterior = semana.semanasAntes(1);
        ContaCriada comecouNaSegunda = criador.criar("Começou na segunda", SENHA_DE_TESTE);
        Balcao daSegunda = abrirBalcao(comecouNaSegunda);
        UUID cafe = produto(comecouNaSegunda, "Café coado", "un");
        daSegunda.vender(anterior.segunda(), 23, item(cafe, "2", "5.00"));
        daSegunda.vender(semana.segunda(), 9, item(cafe, "1", "5.00"));

        ContaCriada comecouNaTerca = criador.criar("Começou na terça", SENHA_DE_TESTE);
        Balcao daTerca = abrirBalcao(comecouNaTerca);
        UUID pao = produto(comecouNaTerca, "Pão de queijo", "un");
        daTerca.vender(anterior.segunda().plusDays(1), 0, item(pao, "2", "5.00"));
        daTerca.vender(semana.segunda(), 9, item(pao, "1", "5.00"));

        ContaCriada fechouNaAnterior = criador.criar("Fechou na anterior", SENHA_DE_TESTE);
        Balcao deFerias = abrirBalcao(fechouNaAnterior);
        UUID suco = produto(fechouNaAnterior, "Suco de laranja", "un");
        deFerias.vender(semana.semanasAntes(2).segunda(), 9, item(suco, "1", "5.00"));
        deFerias.vender(semana.segunda(), 9, item(suco, "1", "5.00"));

        volta.percorrerAsContas(segundaAs(7));

        assertThat(corpoPara(comecouNaSegunda))
                .contains("\nSemana anterior: R$ 10,00. Caiu R$ 5,00 (50%).\n");
        assertThat(corpoPara(comecouNaTerca)).contains(
                "\nSemana anterior: ainda não há uma semana inteira de vendas para comparar.\n");
        assertThat(corpoPara(fechouNaAnterior)).contains("\nSemana anterior: nenhuma venda.\n");
    }

    @Test
    @DisplayName("parou de vender é o item ativo que vendeu nas quatro semanas anteriores e não nesta")
    void pararamDeVender() {
        ContaCriada conta = criador.criar("Mercearia da Praça", SENHA_DE_TESTE);
        Balcao balcao = abrirBalcao(conta);
        UUID continua = produto(conta, "Café coado", "un");
        UUID falhouUmaSemana = produto(conta, "Bolo de milho", "un");
        UUID inativado = produto(conta, "Torta antiga", "un");
        UUID entrega = conta.comoUsuario(() -> produtos.cadastrar(TipoProduto.SERVICO,
                new DadosDoProduto("Entrega", Money.de("1.00"), null, null, null, null)));
        // Com a entrega, seis itens pararam; o preço põe Abacaxi e Água empatados no fim da lista.
        UUID[] pararam = {
                produto(conta, "Água de coco", "un"), produto(conta, "Abacaxi", "un"),
                produto(conta, "Esfirra", "un"), produto(conta, "Coxinha", "un"),
                produto(conta, "Empada", "un")};
        String[] precos = {"2.00", "2.00", "3.00", "9.00", "5.00"};
        for (int quantas = 1; quantas <= 4; quantas++) {
            LocalDate dia = semana.semanasAntes(quantas).segunda();
            balcao.vender(dia, 9, item(continua, "1", "4.00"), item(inativado, "1", "50.00"),
                    item(entrega, "1", "7.00"));
            for (int i = 0; i < pararam.length; i++) {
                balcao.vender(dia.plusDays(i), 10, item(pararam[i], "1", precos[i]));
            }
            if (quantas != 3) {
                balcao.vender(dia, 11, item(falhouUmaSemana, "1", "30.00"));
            }
        }
        balcao.vender(semana.segunda(), 9, item(continua, "1", "4.00"));
        conta.comoUsuario(() -> produtos.inativar(inativado));

        volta.percorrerAsContas(segundaAs(7));

        // Do que mais rendeu para o que menos rendeu; o empate, por nome, com Abacaxi antes de Água.
        assertThat(corpoPara(conta)).contains("""

                Pararam de vender, depois de vender em cada uma das quatro semanas anteriores:
                - Coxinha
                - Entrega
                - Empada
                - Esfirra
                - Abacaxi
                E mais 1 item.

                """);
    }

    @Test
    @DisplayName("sem quatro semanas de vendas a seção não aparece; com elas e nada parado, diz que não há nada")
    void pararamDeVenderPedeHistoria() {
        ContaCriada comHistoria = criador.criar("Com quatro semanas", SENHA_DE_TESTE);
        Balcao antigo = abrirBalcao(comHistoria);
        UUID cafe = produto(comHistoria, "Café coado", "un");
        antigo.vender(semana.semanasAntes(4).segunda(), 23, item(cafe, "1", "4.00"));
        antigo.vender(semana.segunda(), 9, item(cafe, "1", "4.00"));

        ContaCriada semHistoria = criador.criar("Com três semanas e meia", SENHA_DE_TESTE);
        Balcao novo = abrirBalcao(semHistoria);
        UUID pao = produto(semHistoria, "Pão de queijo", "un");
        novo.vender(semana.semanasAntes(4).segunda().plusDays(1), 0, item(pao, "1", "4.00"));
        novo.vender(semana.segunda(), 9, item(pao, "1", "4.00"));

        volta.percorrerAsContas(segundaAs(7));

        assertThat(corpoPara(comHistoria))
                .contains("\nPararam de vender: nenhum item que vendia toda semana.\n");
        assertThat(corpoPara(semHistoria)).doesNotContain("Pararam de vender");
    }

    @Test
    @DisplayName("o estoque baixo só aparece com o controle ligado, com o saldo negativo primeiro e até dez")
    void estoqueBaixo() {
        ContaCriada semControle = contaComVendaNaSemana("Salão da Ana");
        ContaCriada emDia = contaComVendaNaSemana("Loja em dia");
        criador.habilitarEstoque(emDia.contaId());
        emDia.comoUsuario(() -> estoque.registrarEntrada(
                produtos.listarAtivos().getFirst().getId(), BigDecimal.TEN, null));

        ContaCriada comControle = criador.criar("Mercado Grande", SENHA_DE_TESTE);
        criador.habilitarEstoque(comControle.contaId());
        Balcao balcao = abrirBalcao(comControle);
        // Doze produtos zerados, que é o que o mínimo de nascença marca, e um com saldo negativo.
        for (int i = 1; i <= 12; i++) {
            produto(comControle, "Produto %02d".formatted(i), "un");
        }
        UUID negativo = produto(comControle, "Vinho", null);
        comControle.comoUsuario(() ->
                estoque.ajustar(negativo, new BigDecimal("-2"), "contagem"));
        balcao.vender(semana.segunda(), 9, item(negativo, "1", "30.00"));

        volta.percorrerAsContas(segundaAs(7));

        assertThat(corpoPara(semControle)).doesNotContain("Estoque baixo");
        assertThat(corpoPara(emDia)).contains("\nEstoque baixo hoje: nenhum produto.\n");
        assertThat(corpoPara(comControle)).contains("""

                Estoque baixo hoje:
                - Vinho: -2 (mínimo 0)
                - Produto 01: 0 un (mínimo 0 un)
                - Produto 02: 0 un (mínimo 0 un)
                """, """
                - Produto 09: 0 un (mínimo 0 un)
                E mais 3 produtos, na tela Estoque.

                """).doesNotContain("Produto 10");
    }

    @Test
    @DisplayName("o fiado é o que a tela mostra: o saldo das vendas concluídas, com o já recebido descontado")
    void fiadoIgualAoDaTela() {
        ContaCriada conta = criador.criar("Empório da Vila", SENHA_DE_TESTE);
        Balcao balcao = abrirBalcao(conta);
        // Duas vendas da mesma cliente, uma com recebimentos; a de outro cliente; e a já quitada.
        UUID lia = balcao.venderFiado(semana.segunda(), "Lia Fernandes", "30.00", "12.50");
        balcao.venderFiadoDe(lia, semana.segunda().plusDays(1), "10.00", null);
        balcao.venderFiado(semana.segunda().plusDays(2), "Joaquim Souza", "100.00", null);
        balcao.venderFiado(semana.segunda().plusDays(3), "Rita Alves", "40.00", "40.00");
        balcao.fiadoCancelado(semana.segunda().plusDays(4), "Bento Lima", "500.00");

        Money daTela = conta.comoUsuario(() -> vendaService.dividasEmAberto().stream()
                .map(divida -> divida.saldoDevedor()).reduce(Money.ZERO, Money::somar));
        long devedores = conta.comoUsuario(() -> vendaService.dividasEmAberto().stream()
                .map(divida -> divida.clienteId()).distinct().count());
        assertThat(daTela).isEqualTo(Money.de("127.50"));
        assertThat(devedores).isEqualTo(2);

        volta.percorrerAsContas(segundaAs(7));

        assertThat(corpoPara(conta)).contains("\nFiado em aberto hoje: R$ 127,50, de 2 clientes.\n")
                .doesNotContain("Lia", "Joaquim", "Rita", "Bento");
    }

    @Test
    @DisplayName("o resumo de uma Conta não leva nada de outra, e o registro de quem recebeu é só dela")
    void isolamentoEntreContas() {
        ContaCriada contaA = criador.criar("Cafeteria Aurora", SENHA_DE_TESTE);
        ContaCriada contaB = criador.criar("Padaria Central", SENHA_DE_TESTE);
        criador.habilitarEstoque(contaA.contaId());
        criador.habilitarEstoque(contaB.contaId());
        Balcao deA = abrirBalcao(contaA);
        Balcao deB = abrirBalcao(contaB);
        UUID croissant = produto(contaA, "Croissant da Aurora", "un");
        UUID sonho = produto(contaB, "Sonho da Central", "un");
        UUID pao = produto(contaB, "Pão da Central", "un");
        deA.vender(semana.semanasAntes(4).segunda(), 9, item(croissant, "1", "7.00"));
        deA.vender(semana.segunda(), 9, item(croissant, "1", "7.00"));
        for (int quantas = 1; quantas <= 4; quantas++) {
            deB.vender(semana.semanasAntes(quantas).segunda(), 9, item(sonho, "1", "11.00"));
        }
        deB.vender(semana.segunda(), 9, item(pao, "10", "50.00"));
        deB.venderFiado(semana.segunda(), "Lia Fernandes", "300.00", null);
        // A chave estrangeira não exige a mesma Conta: uma venda de B com o produto e a sessão de A.
        vendas.criarConcluidaEm(contaB.contaId(), deA.sessao(), contaB.usuarioId(), croissant,
                Money.de("900.00"), noBalcao(semana.segunda(), 10));

        volta.percorrerAsContas(segundaAs(7));

        assertThat(ses.pedidos()).hasSize(2);
        assertThat(corpoPara(contaA))
                .contains("Resumo da semana de Cafeteria Aurora", "Faturamento: R$ 7,00 em 1 venda.",
                        "Melhor dia: segunda-feira,", "nenhum item que vendia toda semana",
                        "- Croissant da Aurora: 0 un", "Fiado em aberto hoje: nenhum.")
                .doesNotContain("Central", "R$ 11,00", "R$ 300,00", "R$ 500,00", "R$ 900,00");
        assertThat(corpoPara(contaB))
                .contains("Faturamento: R$ 1.700,00 em 3 vendas.", "- Sonho da Central",
                        "Fiado em aberto hoje: R$ 300,00, de 1 cliente.")
                .doesNotContain("Aurora", "R$ 7,00");
        assertThat(quemRecebeu(contaA)).containsExactly(contaA.usuarioId());
        assertThat(quemRecebeu(contaB)).containsExactly(contaB.usuarioId());
    }

    @Test
    @DisplayName("a volta está agendada para toda hora cheia, e a das 7h de segunda-feira no balcão é uma delas")
    void agendadaEmHoraCheia() {
        List<CronTask> daVolta = agendamentos.stream()
                .flatMap(agendamento -> agendamento.getScheduledTasks().stream())
                .map(ScheduledTask::getTask)
                .filter(CronTask.class::isInstance)
                .map(CronTask.class::cast)
                .filter(tarefa -> tarefa.toString().contains("VoltaDoResumoSemanal.aCadaHora"))
                .toList();

        assertThat(daVolta).hasSize(1);
        CronExpression expressao = CronExpression.parse(daVolta.getFirst().getExpression());
        assertThat(expressao.next(segundaAs(7).minusSeconds(1).atZone(ZoneOffset.UTC)).toInstant())
                .isEqualTo(segundaAs(7));
        assertThat(expressao.next(segundaAs(7).atZone(ZoneOffset.UTC)).toInstant())
                .isEqualTo(segundaAs(8));
    }

    private Instant segundaAs(int hora) {
        return segundaAs(semana, hora);
    }

    /** A hora da segunda-feira em que o resumo da semana sai; 24 é a meia-noite de terça. */
    private static Instant segundaAs(SemanaResumida semana, int hora) {
        return noBalcao(semana.domingo().plusDays(1), hora);
    }

    private static Instant noBalcao(LocalDate dia, int hora) {
        return FusoDeReferencia.inicioDoDia(dia).plusSeconds(hora * 3600L);
    }

    private List<UUID> quemRecebeu(ContaCriada conta) {
        return TenantContext.executarComo(conta.contaId(), () -> envios.findBySemana(semana.segunda())
                .stream().map(EnvioDoResumoSemanal::getUsuarioId).toList());
    }

    private String corpoPara(ContaCriada conta) {
        List<SendEmailRequest> daConta = ses.pedidos().stream()
                .filter(pedido -> pedido.destination().toAddresses().contains(conta.email()))
                .toList();
        assertThat(daConta).as("e-mails para " + conta.email()).hasSize(1);
        return corpo(daConta.getFirst());
    }

    private ContaCriada contaComVendaNaSemana(String nome) {
        ContaCriada conta = criador.criar(nome, SENHA_DE_TESTE);
        UUID cafe = produto(conta, "Café coado", "un");
        abrirBalcao(conta).vender(semana.segunda(), 9, item(cafe, "1", "4.50"));
        return conta;
    }

    private UUID produto(ContaCriada conta, String nome, String unidade) {
        return conta.comoUsuario(() -> produtos.cadastrar(TipoProduto.PRODUTO,
                new DadosDoProduto(nome, Money.de("1.00"), null, null, unidade, null)));
    }

    private static ItemDeTeste item(UUID produtoId, String quantidade, String preco) {
        return new ItemDeTeste(produtoId, new BigDecimal(quantidade), Money.de(preco), Money.ZERO);
    }

    private Balcao abrirBalcao(ContaCriada conta) {
        return new Balcao(conta, conta.comoUsuario(() -> caixas.abrir(Money.ZERO)));
    }

    /** Um caixa aberto de uma Conta, que grava vendas no dia que o teste escolhe. */
    private final class Balcao {

        private final ContaCriada conta;
        private final UUID sessao;
        private UUID qualquerProduto;

        private Balcao(ContaCriada conta, UUID sessao) {
            this.conta = conta;
            this.sessao = sessao;
        }

        private UUID sessao() {
            return sessao;
        }

        private void vender(LocalDate dia, int hora, ItemDeTeste... itens) {
            vendas.criarConcluidaComItensEm(conta.contaId(), sessao, conta.usuarioId(),
                    Arrays.asList(itens), noBalcao(dia, hora));
        }

        private void cancelada(LocalDate dia, ItemDeTeste... itens) {
            vendas.criarCanceladaComItensQueConcluiuEm(conta.contaId(), sessao, conta.usuarioId(),
                    Arrays.asList(itens), noBalcao(dia, 12));
        }

        private void aberta(ItemDeTeste... itens) {
            vendas.criarAbertaComItens(conta.contaId(), sessao, conta.usuarioId(),
                    Arrays.asList(itens));
        }

        /** @param recebido nulo quando nada foi recebido; igual ao valor, a venda fica quitada */
        private UUID venderFiado(LocalDate dia, String cliente, String valor, String recebido) {
            UUID clienteId = conta.comoUsuario(() ->
                    clientes.cadastrar(new DadosDoCliente(cliente, null)));
            venderFiadoDe(clienteId, dia, valor, recebido);
            return clienteId;
        }

        private void venderFiadoDe(UUID clienteId, LocalDate dia, String valor, String recebido) {
            gravarFiado(clienteId, dia, valor, recebido, StatusVenda.CONCLUIDA);
        }

        private void fiadoCancelado(LocalDate dia, String cliente, String valor) {
            UUID clienteId = conta.comoUsuario(() ->
                    clientes.cadastrar(new DadosDoCliente(cliente, null)));
            gravarFiado(clienteId, dia, valor, null, StatusVenda.CANCELADA);
        }

        /** O valor recebido entra em dois recebimentos, para a soma não depender de haver um só. */
        private void gravarFiado(UUID clienteId, LocalDate dia, String valor, String recebido,
                StatusVenda status) {
            Instant concluidaEm = noBalcao(dia, 10);
            Money total = Money.de(valor);
            if (qualquerProduto == null) {
                // Com estoque de sobra, para não entrar na lista do estoque baixo da Conta.
                qualquerProduto = conta.comoUsuario(() -> produtos.cadastrar(TipoProduto.SERVICO,
                        new DadosDoProduto("Encomenda", Money.de("1.00"), null, null, null, null)));
            }
            List<ItemVenda> itens = List.of(new ItemVenda(UUID.randomUUID(), qualquerProduto,
                    BigDecimal.ONE, total, Money.ZERO, concluidaEm));
            boolean quitada = valor.equals(recebido);
            Pagamento fiado = new Pagamento(UUID.randomUUID(), FormaPagamento.FIADO, total,
                    quitada ? StatusPagamento.CONFIRMADO : StatusPagamento.PENDENTE, Money.ZERO,
                    concluidaEm);
            List<Recebimento> recebimentos = recebido == null ? List.of()
                    : List.of(recebimento("1.00", concluidaEm), recebimento(Money.de(recebido)
                            .subtrair(Money.de("1.00")).toString(), concluidaEm));
            vendas.gravar(conta.contaId(), Venda.reconstituir(UUID.randomUUID(), sessao,
                    conta.usuarioId(), clienteId, status, total, Money.ZERO, concluidaEm, concluidaEm,
                    itens, List.of(fiado), recebimentos));
        }

        private Recebimento recebimento(String valor, Instant criadoEm) {
            return new Recebimento(UUID.randomUUID(), sessao, Money.de(valor),
                    FormaPagamento.DINHEIRO, criadoEm, null);
        }
    }
}
