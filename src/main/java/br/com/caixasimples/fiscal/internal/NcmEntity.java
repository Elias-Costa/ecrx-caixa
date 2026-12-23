package br.com.caixasimples.fiscal.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Linha da Nomenclatura Comum do Mercosul, a tabela que diz o que é cada mercadoria.
 *
 * <p><strong>Não tem {@code @TenantId} de propósito:</strong> é referência da plataforma, publicada pelo
 * governo e igual para todo negócio. Nenhuma Conta a escreve, e o que é da Conta só guarda o código.
 *
 * <p>Guarda também os capítulos e as posições, porque a descrição do item muitas vezes é só Outros, e
 * quem procura precisa do caminho até ele. Só o código de oito dígitos classifica um produto.
 */
@Entity
@Table(name = "ncm")
class NcmEntity implements LinhaOficial<NcmEntity.Dados> {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String codigo;

    @Column(nullable = false)
    private String descricao;

    @Column(name = "inicio_vigencia", nullable = false)
    private LocalDate inicioDaVigencia;

    @Column(name = "fim_vigencia")
    private LocalDate fimDaVigencia;

    protected NcmEntity() {
        // exigido pelo JPA
    }

    NcmEntity(Dados publicados) {
        this.id = UUID.randomUUID();
        this.codigo = publicados.codigo();
        atualizar(publicados);
    }

    @Override
    public void atualizar(Dados publicados) {
        this.descricao = publicados.descricao();
        this.inicioDaVigencia = publicados.inicioDaVigencia();
        this.fimDaVigencia = publicados.fimDaVigencia();
    }

    @Override
    public Dados paraDados() {
        return new Dados(codigo, descricao, inicioDaVigencia, fimDaVigencia);
    }

    /** Existe para o teste afirmar que a reimportação mantém a mesma linha. */
    UUID getId() {
        return id;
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
     * @param codigo        sem os pontos, de dois a oito dígitos
     * @param fimDaVigencia nulo enquanto o código está em vigor
     */
    record Dados(String codigo, String descricao, LocalDate inicioDaVigencia,
            LocalDate fimDaVigencia) implements LinhaOficial.Dados {
    }
}
