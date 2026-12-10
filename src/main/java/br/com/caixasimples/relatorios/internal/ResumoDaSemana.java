package br.com.caixasimples.relatorios.internal;

import br.com.caixasimples.shared.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * O conteúdo do resumo de uma semana: o faturamento ao lado do da semana anterior, o dia em que mais
 * entrou, o que parou de vender, o estoque baixo e o fiado em aberto.
 *
 * <p><strong>Componente nulo é seção que não se aplica a esta Conta</strong>, e por isso não sai no
 * e-mail: o estoque de quem não o controla, ou a comparação de quem ainda não tem uma semana inteira
 * atrás. Uma seção que se aplica e não tem nada a dizer vem vazia, e o texto diz que não há nada. Sem a
 * diferença, quem lê não saberia se está tudo em dia ou se o resumo falhou.
 *
 * <p>Nenhum nome de pessoa: o fiado é o total e a quantidade de clientes. O e-mail pode parar numa
 * caixa de correio fora do país, escolhida pelo administrador, e sem nome de pessoa nenhum dado de
 * Cliente vai junto.
 *
 * @param semana             a semana resumida
 * @param faturamento        a soma das vendas concluídas na semana
 * @param quantidadeDeVendas quantas; nunca zero, porque a semana sem venda não gera resumo
 * @param anterior           o faturamento da semana anterior; nulo enquanto a Conta não a teve inteira
 * @param melhorDia          o dia de maior faturamento, o primeiro no empate; nulo quando o faturamento
 *                           da semana é zero
 * @param pararamDeVender    os nomes dos itens que vendiam toda semana e não venderam nesta, do que mais
 *                           rendia para o que menos rendia; nulo enquanto a Conta não tem as quatro
 *                           semanas de vendas que a pergunta pede
 * @param estoqueBaixo       os produtos no mínimo ou abaixo dele, na ordem da tela de estoque; nulo na
 *                           Conta que não controla estoque
 * @param fiadoEmAberto      quanto os clientes devem agora
 * @param clientesQueDevem   quantos clientes devem agora
 */
record ResumoDaSemana(SemanaResumida semana, Money faturamento, long quantidadeDeVendas,
        Anterior anterior, MelhorDia melhorDia, Lista<String> pararamDeVender,
        Lista<ProdutoNoMinimo> estoqueBaixo, Money fiadoEmAberto, long clientesQueDevem) {

    ResumoDaSemana {
        Objects.requireNonNull(semana, "semana nao pode ser nula");
        Objects.requireNonNull(faturamento, "faturamento nao pode ser nulo");
        Objects.requireNonNull(fiadoEmAberto, "fiadoEmAberto nao pode ser nulo");
    }

    /** @param quantidadeDeVendas zero na semana em que a Conta, já em uso, não vendeu */
    record Anterior(Money faturamento, long quantidadeDeVendas) {
    }

    record MelhorDia(LocalDate dia, Money faturamento) {
    }

    /** @param unidade nula quando o produto não tem unidade cadastrada */
    record ProdutoNoMinimo(String nome, String unidade, BigDecimal saldo, BigDecimal minimo) {
    }

    /**
     * O começo de uma lista e quantos ficaram de fora, para o e-mail não virar o catálogo inteiro.
     *
     * @param primeiros vazia quando não há nenhum, nunca nula
     * @param deFora    zero quando a lista coube inteira
     */
    record Lista<T>(List<T> primeiros, int deFora) {

        Lista {
            primeiros = List.copyOf(primeiros);
        }

        /** Os primeiros da lista, até o máximo, e a conta dos que passaram dele. */
        static <T> Lista<T> ate(int maximo, List<T> todos) {
            int cabem = Math.min(maximo, todos.size());
            return new Lista<>(todos.subList(0, cabem), todos.size() - cabem);
        }
    }
}
