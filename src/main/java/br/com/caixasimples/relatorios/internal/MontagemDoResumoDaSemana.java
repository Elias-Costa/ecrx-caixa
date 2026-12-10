package br.com.caixasimples.relatorios.internal;

import br.com.caixasimples.cadastro.application.ProdutoService;
import br.com.caixasimples.cadastro.application.ProdutoService.EstoqueDoProduto;
import br.com.caixasimples.contas.application.ContaService;
import br.com.caixasimples.pagamentos.FormaPagamento;
import br.com.caixasimples.pagamentos.StatusPagamento;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.Anterior;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.Lista;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.MelhorDia;
import br.com.caixasimples.relatorios.internal.ResumoDaSemana.ProdutoNoMinimo;
import br.com.caixasimples.shared.FusoDeReferencia;
import br.com.caixasimples.shared.Money;
import br.com.caixasimples.vendas.StatusVenda;
import java.math.BigDecimal;
import java.text.Collator;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.stereotype.Component;

/**
 * Lê do banco o resumo de uma semana, já sob a Conta e a transação que a volta do envio abriu.
 *
 * <p><strong>As vendas são as da tela de relatórios:</strong> só a CONCLUIDA, no dia da conclusão no
 * fuso do balcão. O melhor dia sai da mesma soma da tela, pedida uma vez por dia, e o total da semana é
 * a soma dos sete, para os dois nunca discordarem.
 *
 * <p><strong>O estoque baixo e o fiado são de agora</strong>, e não da semana: são o que falta comprar e
 * cobrar quando o e-mail chega. O estoque baixo é perguntado ao cadastro, que tem a regra do mínimo, e
 * não repetido aqui, para o e-mail e a tela darem a mesma lista.
 */
@Component
class MontagemDoResumoDaSemana {

    /** Por quantas semanas seguidas um item precisa ter vendido para a falta dele ser novidade. */
    private static final int SEMANAS_SEGUIDAS = 4;

    private static final int MAXIMO_DOS_QUE_PARARAM = 5;

    private static final int MAXIMO_DO_ESTOQUE = 10;

    private static final Locale PORTUGUES_DO_BRASIL = Locale.forLanguageTag("pt-BR");

    private final VendaParaRelatorioRepository vendas;
    private final ItemVendaParaRelatorioRepository itens;
    private final ProdutoService produtos;
    private final ContaService contas;

    MontagemDoResumoDaSemana(VendaParaRelatorioRepository vendas,
            ItemVendaParaRelatorioRepository itens, ProdutoService produtos, ContaService contas) {
        this.vendas = vendas;
        this.itens = itens;
        this.produtos = produtos;
        this.contas = contas;
    }

    /** O resumo da semana, ou vazio quando a Conta não concluiu nenhuma venda nela. */
    Optional<ResumoDaSemana> da(SemanaResumida semana) {
        Money faturamento = Money.ZERO;
        long quantidadeDeVendas = 0;
        MelhorDia melhorDia = null;
        for (LocalDate dia : semana.dias()) {
            TotaisDeVendas doDia = vendas.totaisEntre(StatusVenda.CONCLUIDA,
                    FusoDeReferencia.inicioDoDia(dia), FusoDeReferencia.inicioDoDiaSeguinte(dia), null);
            Money total = zeroSeNulo(doDia.total());
            faturamento = faturamento.somar(total);
            quantidadeDeVendas += doDia.quantidade();
            // Maior, e não maior ou igual: no empate, fica o primeiro; e um dia de zero não é o melhor.
            Money melhorAteAqui = melhorDia == null ? Money.ZERO : melhorDia.faturamento();
            if (total.valor().compareTo(melhorAteAqui.valor()) > 0) {
                melhorDia = new MelhorDia(dia, total);
            }
        }
        if (quantidadeDeVendas == 0) {
            return Optional.empty();
        }

        // Nunca nulo daqui em diante: a semana teve venda.
        Instant primeiraVenda = vendas.primeiraConclusao(StatusVenda.CONCLUIDA);
        TotaisDeVendas fiado = vendas.fiadoNaoQuitado(StatusVenda.CONCLUIDA, FormaPagamento.FIADO,
                StatusPagamento.PENDENTE);
        BigDecimal jaRecebido = vendas.recebidoDoFiadoEmAberto(StatusVenda.CONCLUIDA,
                FormaPagamento.FIADO, StatusPagamento.PENDENTE);

        return Optional.of(new ResumoDaSemana(semana, faturamento, quantidadeDeVendas,
                anterior(semana.semanasAntes(1), primeiraVenda), melhorDia,
                pararamDeVender(semana, primeiraVenda), estoqueBaixo(),
                zeroSeNulo(fiado.total()).subtrair(zeroSeNulo(jaRecebido)), fiado.quantidade()));
    }

    /** O faturamento da semana anterior, ou nulo se a Conta ainda não a teve inteira. */
    private Anterior anterior(SemanaResumida semana, Instant primeiraVenda) {
        if (!semana.inteiraDesde(primeiraVenda)) {
            return null;
        }
        TotaisDeVendas totais = vendas.totaisEntre(StatusVenda.CONCLUIDA, semana.inicioInclusivo(),
                semana.fimExclusivo(), null);
        return new Anterior(zeroSeNulo(totais.total()), totais.quantidade());
    }

    /**
     * Os itens ativos que venderam em cada uma das quatro semanas anteriores e não venderam nesta, do
     * que mais rendeu nelas para o que menos rendeu. Nulo enquanto a Conta não tem essas quatro semanas:
     * dizer que nada parou de vender, sem história para comparar, seria falso.
     *
     * <p>Toda semana, e não uma venda qualquer no mês: o item de giro lento passa semanas sem vender
     * sem ter parado, e apareceria aqui quase sempre.
     */
    private Lista<String> pararamDeVender(SemanaResumida semana, Instant primeiraVenda) {
        if (!semana.semanasAntes(SEMANAS_SEGUIDAS).inteiraDesde(primeiraVenda)) {
            return null;
        }
        Set<UUID> venderamNesta = vendidosEm(semana).stream()
                .map(ProdutoVendido::produtoId)
                .collect(Collectors.toSet());
        // Cada consulta traz um item uma vez só: quatro linhas do mesmo item são as quatro semanas.
        Map<UUID, List<ProdutoVendido>> semanasDeCadaItem = IntStream
                .rangeClosed(1, SEMANAS_SEGUIDAS)
                .mapToObj(quantas -> vendidosEm(semana.semanasAntes(quantas)))
                .flatMap(List::stream)
                .collect(Collectors.groupingBy(ProdutoVendido::produtoId));

        List<String> nomes = semanasDeCadaItem.values().stream()
                .filter(semanas -> semanas.size() == SEMANAS_SEGUIDAS)
                .filter(semanas -> !venderamNesta.contains(semanas.getFirst().produtoId()))
                .sorted(Comparator.comparing(MontagemDoResumoDaSemana::rendeu).reversed()
                        .thenComparing(semanas -> semanas.getFirst().nome(), ordemAlfabetica()))
                .map(semanas -> semanas.getFirst().nome())
                .toList();
        return Lista.ate(MAXIMO_DOS_QUE_PARARAM, nomes);
    }

    private List<ProdutoVendido> vendidosEm(SemanaResumida semana) {
        return itens.ativosVendidosEntre(StatusVenda.CONCLUIDA, semana.inicioInclusivo(),
                semana.fimExclusivo());
    }

    private static BigDecimal rendeu(List<ProdutoVendido> semanas) {
        return semanas.stream().map(ProdutoVendido::valor).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Os produtos no mínimo ou abaixo dele, na ordem da tela de estoque: o saldo negativo primeiro,
     * porque é contagem errada, e depois por nome. Nulo na Conta que não controla estoque.
     */
    private Lista<ProdutoNoMinimo> estoqueBaixo() {
        if (!contas.estoqueHabilitado()) {
            return null;
        }
        List<ProdutoNoMinimo> baixos = produtos.listarComEstoqueBaixo().stream()
                .sorted(Comparator
                        .comparing((EstoqueDoProduto produto) -> produto.estoqueAtual().signum() >= 0)
                        .thenComparing(EstoqueDoProduto::nome, ordemAlfabetica()))
                .map(produto -> new ProdutoNoMinimo(produto.nome(), produto.unidade(),
                        produto.estoqueAtual(), produto.estoqueMinimo()))
                .toList();
        return Lista.ate(MAXIMO_DO_ESTOQUE, baixos);
    }

    /** A do português: Água vem antes de Bolo, e não depois de Queijo. */
    private static Collator ordemAlfabetica() {
        return Collator.getInstance(PORTUGUES_DO_BRASIL);
    }

    // A soma de zero linhas é nula em SQL; para quem lê o resumo, é zero.
    private static Money zeroSeNulo(BigDecimal valor) {
        return valor == null ? Money.ZERO : Money.de(valor);
    }
}
