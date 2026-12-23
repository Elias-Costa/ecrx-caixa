package br.com.caixasimples.fiscal.internal;

/** O regime tributário do emitente, com o código que o documento fiscal usa para ele (CRT). */
public enum RegimeTributario {

    SIMPLES_NACIONAL(1),

    /**
     * Continua no Simples Nacional, mas passou do sublimite de receita: o ICMS e o ISS são recolhidos
     * como no regime normal.
     */
    SIMPLES_ACIMA_DO_SUBLIMITE(2),

    REGIME_NORMAL(3),

    MEI(4);

    private final int crt;

    RegimeTributario(int crt) {
        this.crt = crt;
    }

    public int crt() {
        return crt;
    }
}
