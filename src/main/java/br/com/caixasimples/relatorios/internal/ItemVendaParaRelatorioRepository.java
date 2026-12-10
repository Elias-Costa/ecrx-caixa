package br.com.caixasimples.relatorios.internal;

import br.com.caixasimples.vendas.StatusVenda;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * A consulta do ranking dos mais vendidos sobre {@link ItemVendaParaRelatorio}.
 *
 * <p>Herda de {@link Repository}, o marcador do Spring Data, e não de {@code JpaRepository}, pelo
 * motivo dado em {@link VendaParaRelatorioRepository}: sem {@code save}, {@code delete} nem
 * {@code findAll}, a assinatura é a primeira prova de que este módulo só lê. Não é um repositório
 * de item de venda, que é membro de agregado e nunca teve um; é o lugar da consulta agregada que
 * parte da tabela dele.
 *
 * <p>Toda consulta é filtrada por {@code conta_id} pelo tenant da entidade raiz, inclusive a
 * JPQL abaixo. Não escreva {@code WHERE conta_id} à mão, e não use query nativa: o filtro do
 * Hibernate não alcança SQL nativo.
 */
public interface ItemVendaParaRelatorioRepository extends Repository<ItemVendaParaRelatorio, UUID> {

    /**
     * Os produtos mais vendidos, por quantidade, entre as vendas de um status cuja conclusão caiu
     * no intervalo (RF22).
     *
     * <p><strong>As junções são por id, escritas na consulta</strong>, e não por associação
     * mapeada na entidade: a venda dá o status e o instante da conclusão, o produto dá o nome e a
     * unidade, e nenhum dos dois precisa ser navegável fora daqui. O isolamento vem do tenant
     * declarado em cada mapeamento da consulta, o item, a venda e o produto (RNF05); as chaves
     * estrangeiras só garantem que a venda e o produto existem, não que são da mesma conta.
     *
     * <p><strong>O valor é somado com o mesmo arredondamento do domínio.</strong> Cada item vale
     * quantidade vezes preço, arredondado para centavos <em>naquele item</em>, menos o desconto;
     * é assim que o comprovante fecha linha a linha. O {@code round} de duas casas do Postgres
     * arredonda o meio para longe do zero, que é exatamente o meio para cima do domínio enquanto o
     * valor não é negativo, e quantidade, preço e desconto não são, por restrição da tabela.
     * Somar antes e arredondar depois daria outro número, em centavos, e o relatório deixaria de
     * bater com os comprovantes.
     *
     * <p><strong>O intervalo é semiaberto</strong>, como no faturamento, e o instante que delimita
     * o dia é o da conclusão da venda, pelo mesmo motivo de lá. Quem calcula os dois instantes no
     * fuso do balcão é {@code shared.FusoDeReferencia}.
     *
     * <p>Empate de quantidade sai em ordem de nome e, num empate de nome, de id, para o ranking
     * ser o mesmo a cada consulta. O {@link Limit} corta no banco, porque um ranking de dez não
     * precisa trazer o catálogo inteiro para descartar o resto em memória.
     *
     * <p><strong>O operador é opcional</strong> (RF24): com {@code usuarioId} nulo a condição
     * some, e o ranking é o da conta inteira. É o mesmo parâmetro, pelo mesmo motivo, de
     * {@link VendaParaRelatorioRepository#totaisEntre}. Não há filtro por forma de pagamento
     * aqui: um item não pertence a uma parcela, e o ranking não teria como repartir uma venda
     * dividida entre as formas.
     *
     * <p>O status é parâmetro, e não literal na consulta, para a regra de quais vendas contam
     * ficar escrita no caso de uso.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.ProdutoVendido(
                p.id, p.nome, p.unidade,
                sum(i.quantidade),
                sum(round(i.quantidade * i.precoUnitario, 2) - i.desconto))
            from ItemVendaParaRelatorio i
              join VendaParaRelatorio v on v.id = i.vendaId
              join ProdutoParaRelatorio p on p.id = i.produtoId
            where v.status = :status
              and v.concluidoEm >= :inicio
              and v.concluidoEm < :fim
              and (:usuarioId is null or v.usuarioId = :usuarioId)
            group by p.id, p.nome, p.unidade
            order by sum(i.quantidade) desc, p.nome asc, p.id asc
            """)
    List<ProdutoVendido> maisVendidosPorQuantidadeEntre(@Param("status") StatusVenda status,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim,
            @Param("usuarioId") UUID usuarioId, Limit limite);

    /**
     * Os mesmos produtos, das mesmas vendas, ordenados pelo valor vendido em vez da quantidade.
     *
     * <p>É a consulta de {@link #maisVendidosPorQuantidadeEntre} com outra ordem, escrita inteira
     * em vez de montada com a ordem como parâmetro: cada uma se lê sozinha, e a ordem por uma soma
     * não cabe num {@code Sort} do Spring Data sem um apelido que a JPQL de construtor não dá. A
     * ordem repete a expressão do valor do {@code select}, com o mesmo arredondamento por item, para
     * o ranking sair na ordem dos números que ele mostra. O empate fica com o nome e o id, como lá.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.ProdutoVendido(
                p.id, p.nome, p.unidade,
                sum(i.quantidade),
                sum(round(i.quantidade * i.precoUnitario, 2) - i.desconto))
            from ItemVendaParaRelatorio i
              join VendaParaRelatorio v on v.id = i.vendaId
              join ProdutoParaRelatorio p on p.id = i.produtoId
            where v.status = :status
              and v.concluidoEm >= :inicio
              and v.concluidoEm < :fim
              and (:usuarioId is null or v.usuarioId = :usuarioId)
            group by p.id, p.nome, p.unidade
            order by sum(round(i.quantidade * i.precoUnitario, 2) - i.desconto) desc,
              p.nome asc, p.id asc
            """)
    List<ProdutoVendido> maisVendidosPorValorEntre(@Param("status") StatusVenda status,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim,
            @Param("usuarioId") UUID usuarioId, Limit limite);

    /**
     * Cada item das vendas de um status cuja conclusão caiu no intervalo, com o tipo do produto e o
     * desconto da venda, para o resumo mensal separar mercadoria de serviço.
     *
     * <p><strong>Devolve itens, e não uma soma por tipo</strong>, porque o desconto dado na venda
     * inteira se reparte entre os itens dela pelo subtotal de cada um, com o centavo do
     * arredondamento num item escolhido; essa conta é por venda e mora no caso de uso, onde se lê.
     * Um mês de um negócio pequeno são alguns milhares de linhas curtas.
     *
     * <p>O subtotal é a mesma expressão do ranking acima, com o arredondamento por item do domínio,
     * para mercadoria mais serviço fechar com o faturamento. As junções são por id, escritas na
     * consulta, e o isolamento vem do tenant de cada mapeamento, o item, a venda e o produto (RNF05).
     *
     * <p>A ordem põe os itens da mesma venda juntos e, dentro dela, na ordem da comanda, que é a
     * ordem do desempate do rateio; o id do item desempata o mesmo instante.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.ItemParaRateio(
                v.id, v.valorDesconto, i.id, i.criadoEm,
                round(i.quantidade * i.precoUnitario, 2) - i.desconto,
                p.tipo)
            from ItemVendaParaRelatorio i
              join VendaParaRelatorio v on v.id = i.vendaId
              join ProdutoParaRelatorio p on p.id = i.produtoId
            where v.status = :status
              and v.concluidoEm >= :inicio
              and v.concluidoEm < :fim
            order by v.id, i.criadoEm, i.id
            """)
    List<ItemParaRateio> itensDasVendasEntre(@Param("status") StatusVenda status,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim);

    /**
     * Cada produto ou serviço ainda ativo que teve venda de um status no intervalo, uma linha por item
     * e sem ordem, para o resumo da semana comparar uma semana com a outra.
     *
     * <p>É a conta do ranking, com o mesmo valor por item, sem o corte e só com o que continua no
     * catálogo: o item inativado parou de vender porque alguém o tirou, e isso não é novidade para
     * ninguém. O catálogo de um negócio pequeno são algumas centenas de itens, e a lista é curta.
     *
     * <p>O isolamento vem do tenant de cada mapeamento, o item, a venda e o produto (RNF05).
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.ProdutoVendido(
                p.id, p.nome, p.unidade,
                sum(i.quantidade),
                sum(round(i.quantidade * i.precoUnitario, 2) - i.desconto))
            from ItemVendaParaRelatorio i
              join VendaParaRelatorio v on v.id = i.vendaId
              join ProdutoParaRelatorio p on p.id = i.produtoId
            where v.status = :status
              and v.concluidoEm >= :inicio
              and v.concluidoEm < :fim
              and p.ativo = true
            group by p.id, p.nome, p.unidade
            """)
    List<ProdutoVendido> ativosVendidosEntre(@Param("status") StatusVenda status,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim);
}
