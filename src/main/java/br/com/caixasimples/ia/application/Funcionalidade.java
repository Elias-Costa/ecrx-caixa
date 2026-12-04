package br.com.caixasimples.ia.application;

import java.util.Objects;

/**
 * O que foi lido numa chamada ao modelo, como o registro de uso o guarda. Cada funcionalidade conta no
 * teto de um recurso só, e a migration amarra as duas colunas com a mesma regra.
 */
public enum Funcionalidade {

    CATALOGO_POR_FOTO(Recurso.CATALOGO),
    CATALOGO_POR_TEXTO(Recurso.CATALOGO),
    PEDIDO_POR_TEXTO(Recurso.PEDIDO);

    private final Recurso recurso;

    Funcionalidade(Recurso recurso) {
        this.recurso = Objects.requireNonNull(recurso);
    }

    /** O recurso em cujo teto esta funcionalidade conta. */
    public Recurso recurso() {
        return recurso;
    }
}
