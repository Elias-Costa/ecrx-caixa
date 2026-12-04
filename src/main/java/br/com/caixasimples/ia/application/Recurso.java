package br.com.caixasimples.ia.application;

/**
 * Um recurso que usa o modelo, com o teto de envios por dia por Conta. O teto é de cada recurso: as
 * leituras de pedido do balcão não gastam o cadastro por foto do dono, nem o contrário.
 *
 * <p>Os números são os do balcão, no teste e no plano pago. O cadastro se faz poucas vezes, e vinte
 * envios num dia cobrem um catálogo inteiro; o pedido chega a cada cliente, e cinquenta leituras cobrem
 * um dia cheio de pedidos por mensagem.
 */
public enum Recurso {

    /** O cadastro do catálogo por foto ou texto. */
    CATALOGO(20),

    /** A leitura do pedido colado, que vira comanda. */
    PEDIDO(50);

    private final int tetoPorDia;

    Recurso(int tetoPorDia) {
        this.tetoPorDia = tetoPorDia;
    }

    /** Quantos envios a Conta faz por dia do balcão neste recurso. */
    public int tetoPorDia() {
        return tetoPorDia;
    }
}
