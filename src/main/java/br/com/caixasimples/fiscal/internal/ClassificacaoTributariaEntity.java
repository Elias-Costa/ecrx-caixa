package br.com.caixasimples.fiscal.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Linha da tabela oficial de classificação tributária do IBS e da CBS (cClassTrib), com a situação
 * tributária (CST) a que ela pertence repetida em cada linha: são poucas, e a consulta é sempre pelas
 * duas juntas.
 *
 * <p><strong>Não tem {@code @TenantId} de propósito:</strong> é referência da plataforma, publicada pelo
 * governo e igual para todo negócio. Nenhuma Conta a escreve, e o que é da Conta só guarda o código.
 */
@Entity
@Table(name = "classificacao_tributaria")
class ClassificacaoTributariaEntity
        implements LinhaOficial<ClassificacaoTributariaEntity.Dados> {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String codigo;

    @Column(nullable = false, updatable = false)
    private String cst;

    @Column(name = "descricao_cst", nullable = false)
    private String descricaoDoCst;

    @Column(nullable = false)
    private String nome;

    @Column(nullable = false)
    private String descricao;

    @Column(name = "reducao_ibs", nullable = false)
    private BigDecimal reducaoDoIbs;

    @Column(name = "reducao_cbs", nullable = false)
    private BigDecimal reducaoDaCbs;

    @Column(name = "vale_na_nfe", nullable = false)
    private boolean valeNaNfe;

    @Column(name = "vale_na_nfce", nullable = false)
    private boolean valeNaNfce;

    @Column(name = "vale_na_nfse", nullable = false)
    private boolean valeNaNfse;

    @Column(name = "inicio_vigencia", nullable = false)
    private LocalDate inicioDaVigencia;

    @Column(name = "fim_vigencia")
    private LocalDate fimDaVigencia;

    @Column(name = "publicada_em", nullable = false)
    private LocalDate publicadaEm;

    @Column(name = "link_da_lei")
    private String linkDaLei;

    protected ClassificacaoTributariaEntity() {
        // exigido pelo JPA
    }

    ClassificacaoTributariaEntity(Dados publicados) {
        this.id = UUID.randomUUID();
        this.codigo = publicados.codigo();
        // O código começa pelo CST: o mesmo código nunca muda de situação tributária.
        this.cst = publicados.cst();
        atualizar(publicados);
    }

    @Override
    public void atualizar(Dados publicados) {
        this.descricaoDoCst = publicados.descricaoDoCst();
        this.nome = publicados.nome();
        this.descricao = publicados.descricao();
        this.reducaoDoIbs = publicados.reducaoDoIbs();
        this.reducaoDaCbs = publicados.reducaoDaCbs();
        this.valeNaNfe = publicados.valeNaNfe();
        this.valeNaNfce = publicados.valeNaNfce();
        this.valeNaNfse = publicados.valeNaNfse();
        this.inicioDaVigencia = publicados.inicioDaVigencia();
        this.fimDaVigencia = publicados.fimDaVigencia();
        this.publicadaEm = publicados.publicadaEm();
        this.linkDaLei = publicados.linkDaLei();
    }

    @Override
    public Dados paraDados() {
        return new Dados(codigo, cst, descricaoDoCst, nome, descricao, reducaoDoIbs, reducaoDaCbs,
                valeNaNfe, valeNaNfce, valeNaNfse, inicioDaVigencia, fimDaVigencia, publicadaEm,
                linkDaLei);
    }

    @Override
    public LocalDate getFimDaVigencia() {
        return fimDaVigencia;
    }

    @Override
    public void encerrar(LocalDate dia) {
        this.fimDaVigencia = dia;
    }

    /**
     * @param codigo        seis dígitos, os três primeiros iguais ao CST
     * @param reducaoDoIbs  em por cento e com duas casas, como o banco devolve, para a comparação de
     *                      duas linhas não acusar diferença entre 60 e 60,00
     * @param reducaoDaCbs  na mesma forma
     * @param fimDaVigencia nulo enquanto o código está em vigor
     * @param linkDaLei     nulo quando a fonte não o traz
     */
    record Dados(String codigo, String cst, String descricaoDoCst, String nome, String descricao,
            BigDecimal reducaoDoIbs, BigDecimal reducaoDaCbs, boolean valeNaNfe, boolean valeNaNfce,
            boolean valeNaNfse, LocalDate inicioDaVigencia, LocalDate fimDaVigencia,
            LocalDate publicadaEm, String linkDaLei) implements LinhaOficial.Dados {
    }
}
