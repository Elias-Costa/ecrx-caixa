package br.com.caixasimples.importacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import br.com.caixasimples.ia.ModeloDeLinguagemDeTeste;
import br.com.caixasimples.ia.application.Recurso;
import br.com.caixasimples.ia.internal.UsoDoModelo;
import br.com.caixasimples.ia.internal.UsoDoModeloRepository;
import br.com.caixasimples.importacao.application.LeituraDoCatalogoService;
import br.com.caixasimples.importacao.application.LeituraDoCatalogoService.TetoDeEnviosException;
import br.com.caixasimples.shared.FusoDeReferencia;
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
 * Isolamento entre contas para {@code uso_do_modelo} (RNF05), no molde de
 * {@code IsolamentoEntreContasTest}: o teto e o registro de uso da conta A não alcançam a conta B.
 *
 * <p>Nenhuma consulta abaixo filtra a Conta à mão. É o {@code @TenantId} de {@link UsoDoModelo} que
 * filtra, e se ele sair este teste quebra: a conta B herdaria o teto batido da A.
 */
class IsolamentoDoUsoDoModeloTest extends TesteDeIntegracao {

    private static final String SENHA = "uma senha longa de teste";

    @Autowired private CriadorDeContaDeTeste criador;
    @Autowired private LeituraDoCatalogoService leitura;
    @Autowired private UsoDoModeloRepository usos;
    @Autowired private ModeloDeLinguagemDeTeste modelo;

    @AfterEach
    void limpar() {
        modelo.restaurar();
        TenantContext.limpar();
        UsuarioContext.limpar();
    }

    @Test
    @DisplayName("a conta A bate o teto; a conta B não vê os envios da A e continua com os vinte dela")
    void tetoERegistroFicamNaPropriaConta() {
        ContaCriada contaA = criador.criar("Cafeteria Aurora", SENHA);
        ContaCriada contaB = criador.criar("Loja da Esquina", SENHA);
        for (int envio = 1; envio <= Recurso.CATALOGO.tetoPorDia(); envio++) {
            contaA.comoUsuario(() -> leitura.lerTexto("Café 5,00"));
        }
        assertThatExceptionOfType(TetoDeEnviosException.class)
                .isThrownBy(() -> contaA.comoUsuario(() -> leitura.lerTexto("Café 5,00")));
        List<UUID> daA = contaA.comoUsuario(() -> usos.findAll().stream().map(UsoDoModelo::getId)
                .toList());
        assertThat(daA).hasSize(Recurso.CATALOGO.tetoPorDia());

        contaB.comoUsuario(() -> {
            assertThat(usos.countByRecursoAndDia(Recurso.CATALOGO, hoje())).as("contagem do teto da conta B").isZero();
            assertThat(usos.findAll()).as("registro de uso da conta B").isEmpty();
            assertThat(usos.findAllById(daA)).as("ids da conta A, lidos como B").isEmpty();
            assertThat(leitura.consultarUso().restantesHoje()).isEqualTo(20);
        });

        contaB.comoUsuario(() -> leitura.lerTexto("Pão 1,00"));

        contaB.comoUsuario(() -> assertThat(usos.findByDiaOrderByOrdemNoDia(hoje()))
                .singleElement()
                .satisfies(uso -> assertThat(uso.getOrdemNoDia())
                        .as("a ordem da B começa em 1, ao lado das vinte da A no mesmo dia")
                        .isEqualTo(1)));
        contaA.comoUsuario(() -> assertThat(usos.countByRecursoAndDia(Recurso.CATALOGO, hoje())).isEqualTo(20));
    }

    private static LocalDate hoje() {
        return LocalDate.now(FusoDeReferencia.DO_BALCAO);
    }
}
