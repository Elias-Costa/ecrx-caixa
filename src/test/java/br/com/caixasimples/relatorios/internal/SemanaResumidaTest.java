package br.com.caixasimples.relatorios.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import br.com.caixasimples.shared.FusoDeReferencia;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Qual semana se resume e a que horas, sem banco e sem Spring. O dia 7 de dezembro de 2026 é uma
 * segunda-feira.
 */
class SemanaResumidaTest {

    private static final SemanaResumida DE_30_DE_NOVEMBRO =
            new SemanaResumida(LocalDate.of(2026, 11, 30));

    @ParameterizedTest
    @ValueSource(strings = {"2026-12-07T07:00", "2026-12-07T07:59:59", "2026-12-07T15:00",
            "2026-12-07T23:00", "2026-12-07T23:59:59"})
    @DisplayName("na segunda-feira, das 7h em diante, a semana a enviar é a que terminou na véspera")
    void naSegundaDas7hEmDiante(String noBalcao) {
        assertThat(SemanaResumida.aEnviarEm(instante(noBalcao))).contains(DE_30_DE_NOVEMBRO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-12-06T07:00", "2026-12-06T23:59:59", "2026-12-07T00:00",
            "2026-12-07T06:59:59", "2026-12-08T00:00", "2026-12-08T07:00", "2026-12-12T07:00"})
    @DisplayName("antes das 7h da segunda-feira e em qualquer outro dia, nada a enviar")
    void foraDaHora(String noBalcao) {
        assertThat(SemanaResumida.aEnviarEm(instante(noBalcao))).isEmpty();
    }

    @Test
    @DisplayName("o dia e a hora são os do balcão, três horas atrás do UTC")
    void noFusoDoBalcao() {
        // 9h59 de segunda em UTC ainda são 6h59 no balcão; 10h, 7h.
        assertThat(SemanaResumida.aEnviarEm(Instant.parse("2026-12-07T09:59:59Z"))).isEmpty();
        assertThat(SemanaResumida.aEnviarEm(Instant.parse("2026-12-07T10:00:00Z")))
                .contains(DE_30_DE_NOVEMBRO);
        // 2h de terça em UTC ainda são 23h de segunda no balcão, a última volta.
        Instant ultima = Instant.parse("2026-12-08T02:00:00Z");
        assertThat(SemanaResumida.aEnviarEm(ultima)).contains(DE_30_DE_NOVEMBRO);
        assertThat(SemanaResumida.ultimaVolta(ultima)).isTrue();
    }

    @Test
    @DisplayName("a última volta é a das 23h, e só ela")
    void ultimaVolta() {
        assertThat(SemanaResumida.ultimaVolta(instante("2026-12-07T22:59:59"))).isFalse();
        assertThat(SemanaResumida.ultimaVolta(instante("2026-12-07T23:00"))).isTrue();
        assertThat(SemanaResumida.ultimaVolta(instante("2026-12-07T07:00"))).isFalse();
    }

    @Test
    @DisplayName("a semana vai de segunda a domingo, e o intervalo da consulta termina na segunda seguinte")
    void limitesDaSemana() {
        SemanaResumida viradaDoAno = new SemanaResumida(LocalDate.of(2026, 12, 28));

        assertThat(viradaDoAno.domingo()).isEqualTo(LocalDate.of(2027, 1, 3));
        assertThat(viradaDoAno.dias()).hasSize(7).startsWith(LocalDate.of(2026, 12, 28))
                .endsWith(LocalDate.of(2027, 1, 3));
        assertThat(viradaDoAno.inicioInclusivo()).isEqualTo(Instant.parse("2026-12-28T03:00:00Z"));
        assertThat(viradaDoAno.fimExclusivo()).isEqualTo(Instant.parse("2027-01-04T03:00:00Z"));
        assertThat(viradaDoAno.semanasAntes(4))
                .isEqualTo(DE_30_DE_NOVEMBRO);
    }

    @Test
    @DisplayName("a semana é inteira para quem fez a primeira venda até a segunda-feira dela, inclusive")
    void semanaInteira() {
        assertThat(DE_30_DE_NOVEMBRO.inteiraDesde(instante("2026-10-01T09:00"))).isTrue();
        assertThat(DE_30_DE_NOVEMBRO.inteiraDesde(instante("2026-11-30T23:59:59"))).isTrue();
        assertThat(DE_30_DE_NOVEMBRO.inteiraDesde(instante("2026-12-01T00:00"))).isFalse();
        assertThat(DE_30_DE_NOVEMBRO.inteiraDesde(instante("2026-12-03T18:00"))).isFalse();
    }

    @Test
    @DisplayName("uma semana que não começa na segunda-feira é recusada")
    void soComecaNaSegunda() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SemanaResumida(LocalDate.of(2026, 12, 1)))
                .withMessageContaining("segunda-feira");
    }

    private static Instant instante(String noBalcao) {
        return LocalDateTime.parse(noBalcao).atZone(FusoDeReferencia.DO_BALCAO).toInstant();
    }
}
