package br.com.caixasimples.ia.internal;

import br.com.caixasimples.ia.application.Funcionalidade;
import br.com.caixasimples.ia.application.Recurso;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.TenantId;

/**
 * Uma chamada ao modelo de linguagem: o que ela custou e quanto demorou. Entidade única, sem regra de
 * negócio e sem membros, como o registro do lote de sincronização.
 *
 * <p><strong>Não guarda conteúdo</strong>: nem a foto, nem o texto, nem os itens lidos, nem quem pediu.
 * A foto pode ter dado de terceiros, como o caderno do fiado fotografado por engano, o pedido colado tem
 * o nome e o telefone de quem pediu, e o que não é gravado não precisa ser apagado.
 *
 * <p><strong>Nasce antes da chamada</strong>, com a ordem do envio no dia, e recebe o resultado depois.
 * Reservar antes é o que segura o teto: dois pedidos simultâneos que contaram o mesmo número disputam a
 * mesma ordem no mesmo recurso, e o índice único da migration V36 recusa o segundo, sem trava. Uma
 * chamada interrompida no meio deixa a linha sem resultado, e ela conta no teto, porque o provedor pode
 * ter cobrado.
 */
@Entity
@Table(name = "uso_do_modelo")
public class UsoDoModelo {

    /** Como a chamada terminou. */
    public enum Resultado { RASCUNHO, TEMPO_ESGOTADO, FALHA_DO_PROVEDOR, FORA_DO_SCHEMA }

    @Id
    private UUID id;

    @TenantId
    @Column(name = "conta_id", nullable = false, updatable = false)
    private UUID contaId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Recurso recurso;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Funcionalidade funcionalidade;

    @Column(nullable = false, updatable = false)
    private String modelo;

    @Column(nullable = false, updatable = false)
    private LocalDate dia;

    @Column(name = "ordem_no_dia", nullable = false, updatable = false)
    private int ordemNoDia;

    @Enumerated(EnumType.STRING)
    @Column
    private Resultado resultado;

    @Column
    private Integer itens;

    @Column(name = "tokens_de_entrada")
    private Integer tokensDeEntrada;

    @Column(name = "tokens_de_saida")
    private Integer tokensDeSaida;

    @Column(name = "custo_em_dolar")
    private BigDecimal custoEmDolar;

    @Column(name = "latencia_ms")
    private Integer latenciaMs;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    protected UsoDoModelo() {
        // exigido pelo JPA
    }

    private UsoDoModelo(Funcionalidade funcionalidade, String modelo, LocalDate dia, int ordemNoDia,
            Instant criadoEm) {
        this.id = UUID.randomUUID();
        this.funcionalidade = Objects.requireNonNull(funcionalidade, "funcionalidade nao pode ser nula");
        this.recurso = funcionalidade.recurso();
        this.modelo = Objects.requireNonNull(modelo, "modelo nao pode ser nulo");
        this.dia = Objects.requireNonNull(dia, "dia nao pode ser nulo");
        if (ordemNoDia < 1) {
            throw new IllegalArgumentException("a ordem do envio no dia comeca em 1: " + ordemNoDia);
        }
        this.ordemNoDia = ordemNoDia;
        this.criadoEm = Objects.requireNonNull(criadoEm, "criadoEm nao pode ser nulo");
    }

    /**
     * O envio reservado, ainda sem resultado. A Conta não entra aqui: o Hibernate a preenche pelo
     * contexto da requisição, como em toda entidade da Conta.
     *
     * @param dia        o dia do balcão em que a chamada começa
     * @param ordemNoDia a posição deste envio no dia da Conta, de 1 ao teto do recurso da
     *                   funcionalidade
     */
    public static UsoDoModelo reservar(Funcionalidade funcionalidade, String modelo, LocalDate dia,
            int ordemNoDia, Instant criadoEm) {
        return new UsoDoModelo(funcionalidade, modelo, dia, ordemNoDia, criadoEm);
    }

    /**
     * O fim da chamada. Os tokens e o custo podem faltar, quando o provedor não os informa ou a
     * chamada não chegou a responder.
     */
    public void registrar(Resultado resultado, Integer itens, Integer tokensDeEntrada,
            Integer tokensDeSaida, BigDecimal custoEmDolar, int latenciaMs) {
        this.resultado = Objects.requireNonNull(resultado, "resultado nao pode ser nulo");
        this.itens = itens;
        this.tokensDeEntrada = tokensDeEntrada;
        this.tokensDeSaida = tokensDeSaida;
        this.custoEmDolar = custoEmDolar;
        this.latenciaMs = latenciaMs;
    }

    public UUID getId() {
        return id;
    }

    public UUID getContaId() {
        return contaId;
    }

    public Recurso getRecurso() {
        return recurso;
    }

    public Funcionalidade getFuncionalidade() {
        return funcionalidade;
    }

    public String getModelo() {
        return modelo;
    }

    public LocalDate getDia() {
        return dia;
    }

    public int getOrdemNoDia() {
        return ordemNoDia;
    }

    public Resultado getResultado() {
        return resultado;
    }

    public Integer getItens() {
        return itens;
    }

    public Integer getTokensDeEntrada() {
        return tokensDeEntrada;
    }

    public Integer getTokensDeSaida() {
        return tokensDeSaida;
    }

    public BigDecimal getCustoEmDolar() {
        return custoEmDolar;
    }

    public Integer getLatenciaMs() {
        return latenciaMs;
    }
}
