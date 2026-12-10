package br.com.caixasimples.relatorios.internal;

import br.com.caixasimples.relatorios.internal.ResumoDaSemana.Anterior;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.Lista;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.MelhorDia;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.ProdutoNoMinimo;
import br.com.caixasimples.shared.FormatoDeTela;
import br.com.caixasimples.shared.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * O assunto e o corpo do e-mail do resumo da semana, em texto puro, com valores, datas e quantidades
 * escritos como a tela os escreve. Texto puro, e não HTML, pela mesma razão do resumo do caixa, em
 * {@link TextoDoResumo}.
 *
 * <p><strong>A seção que não se aplica some, e a que está vazia diz que não há nada.</strong> Sem a
 * frase, o dono não saberia se o estoque está em dia ou se a lista falhou.
 *
 * <p>Nenhum nome de pessoa entra aqui, porque o resumo não os tem. O nome do negócio entra no assunto,
 * para o administrador de mais de uma Conta saber de qual é.
 */
final class TextoDoResumoDaSemana {

    private static final Locale PORTUGUES_DO_BRASIL = Locale.forLanguageTag("pt-BR");

    private static final BigDecimal CEM = new BigDecimal(100);

    private TextoDoResumoDaSemana() {
    }

    static String assunto(String nomeNegocio, SemanaResumida semana) {
        return "Resumo da semana de " + nomeNegocio + ", " + periodo(semana);
    }

    static String corpo(String nomeNegocio, ResumoDaSemana resumo) {
        StringBuilder texto = new StringBuilder();
        texto.append("Resumo da semana de ").append(nomeNegocio).append("\n\n");
        texto.append("De ").append(FormatoDeTela.data(resumo.semana().segunda())).append(" a ")
                .append(FormatoDeTela.data(resumo.semana().domingo())).append(".\n\n");

        texto.append("Faturamento: ").append(FormatoDeTela.reais(resumo.faturamento())).append(" em ")
                .append(contagem(resumo.quantidadeDeVendas(), "venda", "vendas")).append(".\n");
        texto.append("Semana anterior: ")
                .append(comparacao(resumo.faturamento(), resumo.anterior())).append(".\n");
        if (resumo.melhorDia() != null) {
            texto.append("Melhor dia: ").append(melhorDia(resumo.melhorDia())).append(".\n");
        }

        if (resumo.pararamDeVender() != null) {
            texto.append("\n").append(pararamDeVender(resumo.pararamDeVender()));
        }
        if (resumo.estoqueBaixo() != null) {
            texto.append("\n").append(estoqueBaixo(resumo.estoqueBaixo()));
        }
        texto.append("\nFiado em aberto hoje: ")
                .append(fiado(resumo.fiadoEmAberto(), resumo.clientesQueDevem())).append(".\n");

        // O resumo é e-mail de serviço, e quem não o quer precisa saber onde parar sem pedir a ninguém.
        texto.append("\nEste resumo vai para o administrador da Conta toda segunda-feira, se houve"
                + " venda na semana. Para deixar de recebê-lo, use Resumo por e-mail, em Minha conta,"
                + " no aplicativo. Este endereço não recebe respostas.\n");
        return texto.toString();
    }

    private static String periodo(SemanaResumida semana) {
        return "de " + FormatoDeTela.data(semana.segunda()) + " a "
                + FormatoDeTela.data(semana.domingo());
    }

    /**
     * O faturamento da semana anterior e a diferença para ele. Sem percentual quando ele arredonda para
     * zero, que diria que nada mudou ao lado de um valor que mudou, ou quando a anterior faturou zero,
     * que não tem sobre o que calcular.
     */
    private static String comparacao(Money desta, Anterior anterior) {
        if (anterior == null) {
            return "ainda não há uma semana inteira de vendas para comparar";
        }
        if (anterior.quantidadeDeVendas() == 0) {
            return "nenhuma venda";
        }
        String daAnterior = FormatoDeTela.reais(anterior.faturamento());
        BigDecimal diferenca = desta.subtrair(anterior.faturamento()).valor();
        if (diferenca.signum() == 0) {
            return daAnterior + ", o mesmo valor";
        }
        String verbo = diferenca.signum() > 0 ? "Subiu" : "Caiu";
        return daAnterior + ". " + verbo + " " + FormatoDeTela.reais(Money.de(diferenca.abs()))
                + percentual(diferenca.abs(), anterior.faturamento().valor());
    }

    private static String percentual(BigDecimal diferenca, BigDecimal anterior) {
        if (anterior.signum() == 0) {
            return "";
        }
        BigDecimal inteiro = diferenca.multiply(CEM).divide(anterior, 0, RoundingMode.HALF_UP);
        return inteiro.signum() == 0 ? "" : " (" + FormatoDeTela.quantidade(inteiro) + "%)";
    }

    /** O dia da semana antes da data, porque é por ele que o dono reconhece o dia. */
    private static String melhorDia(MelhorDia melhor) {
        LocalDate dia = melhor.dia();
        return dia.getDayOfWeek().getDisplayName(TextStyle.FULL, PORTUGUES_DO_BRASIL) + ", "
                + FormatoDeTela.data(dia) + ", " + FormatoDeTela.reais(melhor.faturamento());
    }

    private static String pararamDeVender(Lista<String> itens) {
        if (itens.primeiros().isEmpty()) {
            return "Pararam de vender: nenhum item que vendia toda semana.\n";
        }
        StringBuilder texto = new StringBuilder(
                "Pararam de vender, depois de vender em cada uma das quatro semanas anteriores:\n");
        itens.primeiros().forEach(nome -> texto.append("- ").append(nome).append("\n"));
        if (itens.deFora() > 0) {
            texto.append("E mais ").append(contagem(itens.deFora(), "item", "itens")).append(".\n");
        }
        return texto.toString();
    }

    private static String estoqueBaixo(Lista<ProdutoNoMinimo> produtos) {
        if (produtos.primeiros().isEmpty()) {
            return "Estoque baixo hoje: nenhum produto.\n";
        }
        StringBuilder texto = new StringBuilder("Estoque baixo hoje:\n");
        for (ProdutoNoMinimo produto : produtos.primeiros()) {
            texto.append("- ").append(produto.nome()).append(": ")
                    .append(comUnidade(produto.saldo(), produto.unidade())).append(" (mínimo ")
                    .append(comUnidade(produto.minimo(), produto.unidade())).append(")\n");
        }
        if (produtos.deFora() > 0) {
            texto.append("E mais ").append(contagem(produtos.deFora(), "produto", "produtos"))
                    .append(", na tela Estoque.\n");
        }
        return texto.toString();
    }

    private static String fiado(Money emAberto, long clientes) {
        return clientes == 0 ? "nenhum"
                : FormatoDeTela.reais(emAberto) + ", de " + contagem(clientes, "cliente", "clientes");
    }

    private static String comUnidade(BigDecimal quantidade, String unidade) {
        String numero = FormatoDeTela.quantidade(quantidade);
        return unidade == null || unidade.isBlank() ? numero : numero + " " + unidade;
    }

    private static String contagem(long quantidade, String singular, String plural) {
        return quantidade + " " + (quantidade == 1 ? singular : plural);
    }
}
