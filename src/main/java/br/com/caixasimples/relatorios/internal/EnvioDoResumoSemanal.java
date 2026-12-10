package br.com.caixasimples.relatorios.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.TenantId;

/**
 * O resumo de uma semana que já foi a um administrador. Entidade única, sem regra de negócio e sem
 * membros, que só nasce, depois que o provedor aceitou o e-mail.
 *
 * <p><strong>É o que impede o segundo envio</strong> quando a aplicação reinicia no meio da
 * segunda-feira: a volta seguinte só manda a quem não tem a linha da semana. Uma linha por administrador,
 * e não por Conta, para a falha no envio a um não repetir o e-mail ao outro.
 *
 * <p>É o único dado que este módulo grava, e é dele: diz o que ele mesmo enviou. O resto do módulo só lê
 * o dos outros.
 *
 * <p>{@code contaId} é preenchido pelo Hibernate a partir do tenant do contexto, e não há construtor que
 * o receba (RNF05).
 */
@Entity
@Table(name = "envio_do_resumo_semanal")
class EnvioDoResumoSemanal {

    @Id
    private UUID id;

    @TenantId
    @Column(name = "conta_id", nullable = false, updatable = false)
    private UUID contaId;

    @Column(name = "usuario_id", nullable = false, updatable = false)
    private UUID usuarioId;

    /** A segunda-feira em que a semana resumida começa. */
    @Column(nullable = false, updatable = false)
    private LocalDate semana;

    @Column(name = "enviado_em", nullable = false, updatable = false)
    private Instant enviadoEm;

    protected EnvioDoResumoSemanal() {
        // exigido pelo JPA
    }

    EnvioDoResumoSemanal(UUID usuarioId, SemanaResumida semana, Instant enviadoEm) {
        this.id = UUID.randomUUID();
        this.usuarioId = Objects.requireNonNull(usuarioId, "usuarioId nao pode ser nulo");
        this.semana = semana.segunda();
        this.enviadoEm = Objects.requireNonNull(enviadoEm, "enviadoEm nao pode ser nulo");
    }

    UUID getUsuarioId() {
        return usuarioId;
    }
}
