package br.com.caixasimples.fiscal.internal;

import java.time.LocalDate;

/**
 * O que as duas tabelas oficiais têm em comum para a importação: um código que identifica a linha e uma
 * vigência que termina em vez de a linha ser apagada.
 *
 * @param <D> os dados de uma linha, como a fonte os publica
 */
interface LinhaOficial<D extends LinhaOficial.Dados> {

    /** Os dados de uma linha publicada. São comparados inteiros para saber se ela mudou. */
    interface Dados {

        String codigo();
    }

    D paraDados();

    /** Troca todos os campos pelos publicados, menos o código, que é o que ligou as duas linhas. */
    void atualizar(D publicados);

    /** Nulo enquanto o código está em vigor. */
    LocalDate getFimDaVigencia();

    /** O código saiu da tabela oficial: deixa de valer, e continua aqui para quem já aponta para ele. */
    void encerrar(LocalDate dia);
}
