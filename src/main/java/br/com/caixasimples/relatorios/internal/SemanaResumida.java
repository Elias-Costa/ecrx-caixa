package br.com.caixasimples.relatorios.internal;

import br.com.caixasimples.shared.FusoDeReferencia;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma semana do balcão, de segunda-feira a domingo, dita pelo primeiro dia dela, e a regra de quando o
 * resumo dela sai por e-mail.
 *
 * <p>O resumo sai na segunda-feira seguinte, a partir das 7h no fuso do balcão: a semana já terminou,
 * com a noite de domingo, e a hora fica longe da manutenção do servidor, que é de madrugada. As voltas
 * do envio continuam até as 23h, para recuperar um servidor fora do ar ou um provedor de e-mail que
 * falhou; depois delas, a semana que não saiu fica sem resumo.
 *
 * <p>Sem relógio próprio: o instante vem de quem chama, e o teste escolhe a segunda-feira.
 *
 * @param segunda a segunda-feira em que a semana começa
 */
record SemanaResumida(LocalDate segunda) {

    private static final int HORA_DA_PRIMEIRA_VOLTA = 7;

    private static final int HORA_DA_ULTIMA_VOLTA = 23;

    SemanaResumida {
        Objects.requireNonNull(segunda, "segunda nao pode ser nula");
        if (segunda.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new IllegalArgumentException("a semana comeca na segunda-feira, e nao em " + segunda);
        }
    }

    /**
     * A semana que terminou ontem, se agora é hora de mandar o resumo dela: segunda-feira, das 7h em
     * diante, no fuso do balcão. Vazio em qualquer outra hora.
     */
    static Optional<SemanaResumida> aEnviarEm(Instant agora) {
        ZonedDateTime noBalcao = agora.atZone(FusoDeReferencia.DO_BALCAO);
        if (noBalcao.getDayOfWeek() != DayOfWeek.MONDAY
                || noBalcao.getHour() < HORA_DA_PRIMEIRA_VOLTA) {
            return Optional.empty();
        }
        return Optional.of(new SemanaResumida(noBalcao.toLocalDate().minusWeeks(1)));
    }

    /** Se esta é a última volta da segunda-feira, depois da qual ninguém tenta de novo. */
    static boolean ultimaVolta(Instant agora) {
        return agora.atZone(FusoDeReferencia.DO_BALCAO).getHour() == HORA_DA_ULTIMA_VOLTA;
    }

    /** A semana que começou esta quantidade de semanas antes desta. */
    SemanaResumida semanasAntes(int quantas) {
        return new SemanaResumida(segunda.minusWeeks(quantas));
    }

    /**
     * Se a Conta que fez a primeira venda neste instante teve esta semana inteira: a venda foi até a
     * segunda-feira dela, inclusive. Quem começou a vender no meio da semana tem só um pedaço dela, e
     * comparar com ele mostraria um crescimento que não houve.
     */
    boolean inteiraDesde(Instant primeiraVenda) {
        return primeiraVenda.isBefore(FusoDeReferencia.inicioDoDiaSeguinte(segunda));
    }

    LocalDate domingo() {
        return segunda.plusDays(6);
    }

    /** Os sete dias, de segunda-feira a domingo. */
    List<LocalDate> dias() {
        return segunda.datesUntil(segunda.plusWeeks(1)).toList();
    }

    /** O primeiro instante da segunda-feira, para o limite inclusivo de uma consulta. */
    Instant inicioInclusivo() {
        return FusoDeReferencia.inicioDoDia(segunda);
    }

    /** O primeiro instante da segunda-feira seguinte, para o limite <strong>exclusivo</strong>. */
    Instant fimExclusivo() {
        return FusoDeReferencia.inicioDoDiaSeguinte(domingo());
    }
}
