package br.com.caixasimples.pedidos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import br.com.caixasimples.ia.ModeloDeLinguagemDeTeste;
import br.com.caixasimples.ia.application.Recurso;
import br.com.caixasimples.ia.internal.UsoDoModelo;
import br.com.caixasimples.ia.internal.UsoDoModeloRepository;
import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import br.com.caixasimples.pedidos.application.LeituraDoPedidoService;
import br.com.caixasimples.pedidos.application.LeituraDoPedidoService.TetoDeLeiturasException;
import br.com.caixasimples.shared.FusoDeReferencia;
import br.com.caixasimples.shared.Perfil;
import br.com.caixasimples.shared.TenantContext;
import br.com.caixasimples.shared.UsuarioContext;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Isolamento entre contas para as leituras de pedido em {@code uso_do_modelo} (RNF05): o teto e o
 * registro de uso do pedido da conta A não alcançam a conta B.
 *
 * <p>Nenhuma consulta abaixo filtra a Conta à mão. É o {@code @TenantId} de {@link UsoDoModelo} que
 * filtra, e se ele sair este teste quebra: a conta B herdaria o teto batido da A.
 */
class IsolamentoDoUsoDoPedidoTest extends TesteDeIntegracao {

    private static final String SENHA = "uma senha longa de teste";

    private static final List<ItemDoCatalogo> CATALOGO = List.of(new ItemDoCatalogo("X-Bacon", "un"));

    @Autowired private CriadorDeContaDeTeste criador;
    @Autowired private LeituraDoPedidoService leitura;
    @Autowired private UsoDoModeloRepository usos;
    @Autowired private ModeloDeLinguagemDeTeste modelo;

    @AfterEach
    void limpar() {
        modelo.restaurar();
        TenantContext.limpar();
        UsuarioContext.limpar();
    }

    @Test
    @DisplayName("a conta A bate o teto do pedido; a conta B não vê as leituras da A e continua com as cinquenta dela")
    void tetoERegistroFicamNaPropriaConta() {
        modelo.responder("{\"itens\": [{\"item\": 1, \"quantidade\": 2, \"trecho\": \"2 xbacon\"}],"
                + " \"naoAchados\": []}");
        ContaCriada contaA = criador.criar("Lanchonete Aurora", SENHA, Perfil.OPERADOR, true);
        ContaCriada contaB = criador.criar("Mercearia da Esquina", SENHA, Perfil.OPERADOR, true);
        int teto = Recurso.PEDIDO.tetoPorDia();
        for (int leituraDoDia = 1; leituraDoDia <= teto; leituraDoDia++) {
            contaA.comoUsuario(() -> leitura.lerTexto("2 xbacon", CATALOGO));
        }
        assertThatExceptionOfType(TetoDeLeiturasException.class)
                .isThrownBy(() -> contaA.comoUsuario(() -> leitura.lerTexto("2 xbacon", CATALOGO)));
        List<UUID> daA = contaA.comoUsuario(() -> usos.findAll().stream().map(UsoDoModelo::getId)
                .toList());
        assertThat(daA).hasSize(teto);

        contaB.comoUsuario(() -> {
            assertThat(usos.countByRecursoAndDia(Recurso.PEDIDO, hoje())).as("contagem do teto da conta B")
                    .isZero();
            assertThat(usos.findAll()).as("registro de uso da conta B").isEmpty();
            assertThat(usos.findAllById(daA)).as("ids da conta A, lidos como B").isEmpty();
            assertThat(leitura.consultarUso().restantesHoje()).isEqualTo(teto);
        });

        contaB.comoUsuario(() -> leitura.lerTexto("1 xbacon", CATALOGO));

        contaB.comoUsuario(() -> assertThat(usos.findByRecursoAndDiaOrderByOrdemNoDia(Recurso.PEDIDO,
                hoje())).singleElement()
                .satisfies(uso -> assertThat(uso.getOrdemNoDia())
                        .as("a ordem da B começa em 1, ao lado das cinquenta da A no mesmo dia")
                        .isEqualTo(1)));
        contaA.comoUsuario(() -> assertThat(usos.countByRecursoAndDia(Recurso.PEDIDO, hoje()))
                .isEqualTo(teto));
    }

    private static LocalDate hoje() {
        return LocalDate.now(FusoDeReferencia.DO_BALCAO);
    }
}
