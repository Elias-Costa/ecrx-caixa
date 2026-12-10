package br.com.caixasimples.relatorios.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import br.com.caixasimples.contas.application.DestinatariosDoResumo;
import br.com.caixasimples.contas.application.DestinatariosDoResumo.Destinatario;
import br.com.caixasimples.contas.application.DestinatariosDoResumo.Destino;
import br.com.caixasimples.shared.ContaId;
import br.com.caixasimples.shared.Money;
import br.com.caixasimples.shared.TenantContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

/**
 * O que o teste com o banco real não provoca: uma Conta que falha inteira, a ordem entre a Conta e a
 * transação, e o resumo desligado. O resto da volta está em {@link ResumoSemanalTest}.
 */
class VoltaDoResumoSemanalTest {

    private static final String REMETENTE = "resumo@caixa.exemplo.test";

    /** 7h de 7 de dezembro de 2026, uma segunda-feira, no fuso do balcão. */
    private static final Instant SEGUNDA_AS_7 = Instant.parse("2026-12-07T10:00:00Z");

    private final DestinatariosDoResumo destinatarios = mock();
    private final EnvioDoResumoSemanalRepository envios = mock();
    private final MontagemDoResumoDaSemana montagem = mock();
    private final EnvioDoResumoSes provedor = mock();
    private final PlatformTransactionManager transacoes = mock();

    @Test
    @DisplayName("a Conta que falha inteira não para a seguinte, e a Conta entra no contexto antes da transação")
    void umaContaQueFalhaNaoParaAsOutras() {
        ContaId comDefeito = ContaId.de(UUID.randomUUID());
        ContaId sadia = ContaId.de(UUID.randomUUID());
        when(destinatarios.todasAsContas()).thenReturn(List.of(comDefeito, sadia));
        when(destinatarios.doResumoSemanal()).thenAnswer(chamada -> {
            if (TenantContext.exigirAtual().equals(comDefeito)) {
                throw new IllegalStateException("defeito na leitura desta Conta");
            }
            return Optional.of(new Destino("Loja da Esquina",
                    List.of(new Destinatario(UUID.randomUUID(), "dona@exemplo.test"))));
        });
        List<ContaId> contaNaAberturaDaTransacao = new ArrayList<>();
        when(transacoes.getTransaction(any())).thenAnswer(chamada -> {
            contaNaAberturaDaTransacao.add(TenantContext.exigirAtual());
            return new SimpleTransactionStatus();
        });
        when(montagem.da(any())).thenAnswer(chamada -> Optional.of(new ResumoDaSemana(
                chamada.getArgument(0), Money.de("10.00"), 1, null, null, null, null, Money.ZERO, 0)));

        volta(REMETENTE).percorrerAsContas(SEGUNDA_AS_7);

        assertThat(contaNaAberturaDaTransacao).containsExactly(sadia);
        verify(provedor).enviar(eq(REMETENTE), eq("dona@exemplo.test"),
                eq("Resumo da semana de Loja da Esquina, de 30/11/2026 a 06/12/2026"), anyString());
        verifyNoMoreInteractions(provedor);
        assertThat(TenantContext.atual()).as("nenhuma Conta sobra na thread da tarefa").isEmpty();
    }

    @Test
    @DisplayName("sem remetente configurado, a volta não lê nem manda nada")
    void semRemetente() {
        volta("").percorrerAsContas(SEGUNDA_AS_7);

        verifyNoInteractions(destinatarios, envios, montagem, provedor, transacoes);
    }

    private VoltaDoResumoSemanal volta(String remetente) {
        return new VoltaDoResumoSemanal(destinatarios, envios, montagem, provedor, transacoes,
                remetente);
    }
}
