package br.com.caixasimples.relatorios.internal;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.caixasimples.relatorios.internal.ResumoDaSemana.Anterior;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.Lista;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.MelhorDia;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.ProdutoNoMinimo;
import br.com.caixasimples.shared.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** O texto do resumo da semana, seção por seção, sem banco e sem Spring. */
class TextoDoResumoDaSemanaTest {

    private static final SemanaResumida SEMANA = new SemanaResumida(LocalDate.of(2026, 11, 30));

    private static final Lista<String> NENHUM_PAROU = Lista.ate(5, List.of());

    private static final Lista<ProdutoNoMinimo> ESTOQUE_EM_DIA = Lista.ate(10, List.of());

    @Test
    @DisplayName("o assunto diz o negócio e a semana")
    void assunto() {
        assertThat(TextoDoResumoDaSemana.assunto("Cafeteria Aurora", SEMANA))
                .isEqualTo("Resumo da semana de Cafeteria Aurora, de 30/11/2026 a 06/12/2026");
    }

    @Test
    @DisplayName("com tudo, o corpo traz as cinco seções, as listas cortadas e onde desligar")
    void corpoInteiro() {
        ResumoDaSemana resumo = new ResumoDaSemana(SEMANA, Money.de("2300.00"), 148,
                new Anterior(Money.de("1980.00"), 131),
                new MelhorDia(LocalDate.of(2026, 12, 5), Money.de("640.00")),
                new Lista<>(List.of("Bolo de fubá", "Suco de laranja"), 1),
                new Lista<>(List.of(
                        new ProdutoNoMinimo("Água mineral", "un", new BigDecimal("0.000"),
                                new BigDecimal("12.000")),
                        new ProdutoNoMinimo("Queijo minas", "kg", new BigDecimal("0.350"),
                                new BigDecimal("2.000")),
                        new ProdutoNoMinimo("Gelo", null, new BigDecimal("-1.000"),
                                BigDecimal.ZERO)), 3),
                Money.de("320.00"), 4);

        assertThat(TextoDoResumoDaSemana.corpo("Cafeteria Aurora", resumo)).isEqualTo("""
                Resumo da semana de Cafeteria Aurora

                De 30/11/2026 a 06/12/2026.

                Faturamento: R$ 2.300,00 em 148 vendas.
                Semana anterior: R$ 1.980,00. Subiu R$ 320,00 (16%).
                Melhor dia: sábado, 05/12/2026, R$ 640,00.

                Pararam de vender, depois de vender em cada uma das quatro semanas anteriores:
                - Bolo de fubá
                - Suco de laranja
                E mais 1 item.

                Estoque baixo hoje:
                - Água mineral: 0 un (mínimo 12 un)
                - Queijo minas: 0,35 kg (mínimo 2 kg)
                - Gelo: -1 (mínimo 0)
                E mais 3 produtos, na tela Estoque.

                Fiado em aberto hoje: R$ 320,00, de 4 clientes.

                Este resumo vai para o administrador da Conta toda segunda-feira, se houve venda na \
                semana. Para deixar de recebê-lo, use Resumo por e-mail, em Minha conta, no \
                aplicativo. Este endereço não recebe respostas.
                """);
    }

    @Test
    @DisplayName("sem nada a dizer, cada seção que se aplica diz que não há nada")
    void secoesVazias() {
        ResumoDaSemana resumo = new ResumoDaSemana(SEMANA, Money.de("9.00"), 1,
                new Anterior(Money.ZERO, 0),
                new MelhorDia(LocalDate.of(2026, 11, 30), Money.de("9.00")),
                NENHUM_PAROU, ESTOQUE_EM_DIA, Money.ZERO, 0);

        assertThat(TextoDoResumoDaSemana.corpo("Loja da Esquina", resumo)).isEqualTo("""
                Resumo da semana de Loja da Esquina

                De 30/11/2026 a 06/12/2026.

                Faturamento: R$ 9,00 em 1 venda.
                Semana anterior: nenhuma venda.
                Melhor dia: segunda-feira, 30/11/2026, R$ 9,00.

                Pararam de vender: nenhum item que vendia toda semana.

                Estoque baixo hoje: nenhum produto.

                Fiado em aberto hoje: nenhum.

                Este resumo vai para o administrador da Conta toda segunda-feira, se houve venda na \
                semana. Para deixar de recebê-lo, use Resumo por e-mail, em Minha conta, no \
                aplicativo. Este endereço não recebe respostas.
                """);
    }

    @Test
    @DisplayName("o que não se aplica à Conta some: estoque sem controle, itens sem história e dia sem faturamento")
    void secoesQueNaoSeAplicam() {
        ResumoDaSemana resumo = new ResumoDaSemana(SEMANA, Money.ZERO, 2, null, null, null, null,
                Money.de("18.50"), 1);

        assertThat(TextoDoResumoDaSemana.corpo("Loja da Esquina", resumo)).isEqualTo("""
                Resumo da semana de Loja da Esquina

                De 30/11/2026 a 06/12/2026.

                Faturamento: R$ 0,00 em 2 vendas.
                Semana anterior: ainda não há uma semana inteira de vendas para comparar.

                Fiado em aberto hoje: R$ 18,50, de 1 cliente.

                Este resumo vai para o administrador da Conta toda segunda-feira, se houve venda na \
                semana. Para deixar de recebê-lo, use Resumo por e-mail, em Minha conta, no \
                aplicativo. Este endereço não recebe respostas.
                """);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "2300.00 | 2620.00 | R$ 2.620,00. Caiu R$ 320,00 (12%).",
            "1980.00 | 1980.00 | R$ 1.980,00, o mesmo valor.",
            // Arredonda para o inteiro mais próximo: 0,5% vira 1%, e 0,4% não vira 0%, some.
            "1005.00 | 1000.00 | R$ 1.000,00. Subiu R$ 5,00 (1%).",
            "1004.00 | 1000.00 | R$ 1.000,00. Subiu R$ 4,00.",
            "15000.00 | 1000.00 | R$ 1.000,00. Subiu R$ 14.000,00 (1.400%).",
            // A anterior teve venda, mas de valor zero: não há sobre o que calcular o percentual.
            "10.00 | 0.00 | R$ 0,00. Subiu R$ 10,00."
    })
    @DisplayName("a comparação diz se subiu ou caiu, de quanto, e o percentual inteiro quando há um")
    void comparacao(String desta, String anterior, String esperado) {
        ResumoDaSemana resumo = new ResumoDaSemana(SEMANA, Money.de(desta), 10,
                new Anterior(Money.de(anterior), 9), null, null, null, Money.ZERO, 0);

        assertThat(TextoDoResumoDaSemana.corpo("Loja da Esquina", resumo))
                .contains("\nSemana anterior: " + esperado + "\n");
    }
}
