package br.com.caixasimples.relatorios.internal;

import br.com.caixasimples.pagamentos.FormaPagamento;
import br.com.caixasimples.pagamentos.StatusPagamento;
import br.com.caixasimples.vendas.StatusVenda;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * As consultas do faturamento e das conferências do cartão e do Pix sobre {@link VendaParaRelatorio}.
 *
 * <p><strong>Herda de {@link Repository}, o marcador do Spring Data, e não de
 * {@code JpaRepository}</strong>, de propósito: assim a interface não tem {@code save},
 * {@code delete} nem {@code findAll}. Este módulo só lê, e a assinatura do repositório é a
 * primeira prova disso, antes de qualquer revisão. Todo repositório de raiz de agregado do sistema
 * herda o completo, porque lá se grava; aqui não há o que gravar.
 *
 * <p><strong>Por que os filtros são parâmetros opcionais na JPQL, e não Specification.</strong>
 * O executor de Specification do Spring Data traz {@code update} e {@code delete} na interface,
 * o que desfaria a garantia acima, e não agrega: devolve entidades, não somas. Os filtros
 * combináveis dos relatórios (RF24) são dois, operador e forma de pagamento, sobre consultas que
 * já são agregações; cada um entra como condição que some quando o parâmetro é nulo, e cada
 * relatório continua uma consulta só, legível de ponta a ponta.
 *
 * <p>Toda consulta é filtrada automaticamente por {@code conta_id} pelo tenant declarado na
 * entidade, <strong>inclusive as JPQL abaixo</strong>. Não escreva {@code WHERE conta_id} à mão, e
 * não use query nativa: o filtro do Hibernate não alcança SQL nativo, e é essa a razão de a soma
 * ser feita em JPQL e não em SQL.
 */
public interface VendaParaRelatorioRepository extends Repository<VendaParaRelatorio, UUID> {

    /**
     * A soma e a contagem das vendas de um status cuja conclusão caiu no intervalo, de todos os
     * operadores ou de um só (RF21, RF24).
     *
     * <p><strong>É a primeira consulta escrita à mão do projeto</strong>, e vale dizer por quê.
     * Todo o resto usa método derivado do nome, que basta para filtrar e ordenar; método derivado
     * não expressa uma soma. A alternativa seria trazer uma projeção por venda e somar em Java, o
     * que faria um relatório de um ano carregar todas as vendas do ano para somar duas casas
     * decimais. A soma é do banco.
     *
     * <p><strong>O intervalo é semiaberto</strong>: {@code >=} no início e {@code <} no fim, como
     * no histórico do caixa, para uma venda concluída exatamente à meia-noite entrar num dia só.
     * Quem calcula os dois instantes no fuso do balcão é {@code shared.FusoDeReferencia}; este
     * método recebe o intervalo já pronto, em UTC, que é como a coluna está gravada.
     *
     * <p><strong>O operador é opcional</strong>: com {@code usuarioId} nulo a condição some, e a
     * consulta é a mesma de antes do filtro. É um parâmetro que aceita nulo, em vez de uma segunda
     * assinatura, porque os filtros se combinam e cada combinação viraria mais uma consulta igual
     * às outras. O Hibernate dá tipo ao parâmetro pela comparação com a coluna, na mesma condição,
     * e é isso que evita a reclamação do Postgres sobre parâmetro sem tipo num {@code is null}
     * solto.
     *
     * <p>Sempre devolve uma linha, mesmo sem venda nenhuma no intervalo: uma agregação sem
     * agrupamento é assim. O {@code total} dessa linha é nulo, e o javadoc de
     * {@link TotaisDeVendas} explica.
     *
     * <p>O status é parâmetro, e não literal na consulta, para a regra de quais vendas contam
     * ficar escrita no caso de uso, ao lado da regra de qual instante delimita o dia.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.TotaisDeVendas(
                sum(v.valorTotal), count(v))
            from VendaParaRelatorio v
            where v.status = :status
              and v.concluidoEm >= :inicio
              and v.concluidoEm < :fim
              and (:usuarioId is null or v.usuarioId = :usuarioId)
            """)
    TotaisDeVendas totaisEntre(@Param("status") StatusVenda status, @Param("inicio") Instant inicio,
            @Param("fim") Instant fim, @Param("usuarioId") UUID usuarioId);

    /**
     * A soma das parcelas de uma forma de pagamento, e a contagem das vendas que as têm, entre as
     * vendas de um status cuja conclusão caiu no intervalo, de todos os operadores ou de um só
     * (RF24).
     *
     * <p><strong>O que se soma aqui é a parcela, e não a venda.</strong> Uma venda paga metade em
     * dinheiro e metade em Pix se reparte entre as duas formas pelo valor de cada parcela; somar o
     * total da venda em cada forma que ela usou faria dinheiro mais Pix mais cartão passar do
     * faturamento. Por isso a consulta junta {@link PagamentoParaRelatorio} por id de venda,
     * escrito na consulta e não por associação mapeada, e soma {@code p.valor}. A venda contada
     * é distinta, porque uma venda pode ter duas parcelas na mesma forma.
     *
     * <p>Só a parcela do status pedido entra na soma; o caso de uso passa CONFIRMADO, porque
     * PENDENTE ainda não entrou e RECUSADO nunca entrou. As vendas são as mesmas de
     * {@link #totaisEntre}: mesmo status, mesmo intervalo semiaberto pelo instante da conclusão,
     * mesmo operador opcional, pelos mesmos motivos.
     *
     * <p>O isolamento vem do tenant declarado em cada mapeamento da consulta, a venda e a parcela
     * (RNF05); a chave estrangeira só garante que a venda existe, não que é da mesma conta.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.TotaisDeVendas(
                sum(p.valor), count(distinct v.id))
            from VendaParaRelatorio v
              join PagamentoParaRelatorio p on p.vendaId = v.id
            where v.status = :status
              and v.concluidoEm >= :inicio
              and v.concluidoEm < :fim
              and p.forma = :forma
              and (p.status = :statusDaParcela
                   or (p.forma = :fiado and p.status = :pendente))
              and (:usuarioId is null or v.usuarioId = :usuarioId)
            """)
    TotaisDeVendas totaisPorFormaEntre(@Param("status") StatusVenda status,
            @Param("forma") FormaPagamento forma,
            @Param("statusDaParcela") StatusPagamento statusDaParcela,
            @Param("fiado") FormaPagamento fiado,
            @Param("pendente") StatusPagamento pendente,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim,
            @Param("usuarioId") UUID usuarioId);

    /**
     * As parcelas de uma forma lançadas no intervalo, de todos os operadores ou de um só, em ordem
     * de lançamento, para a conferência do cartão contra o extrato da operadora.
     *
     * <p><strong>O intervalo é o do lançamento da parcela</strong>, e não o da conclusão da venda:
     * a cobrança passada às 23h58 de uma venda concluída à 0h02 está no extrato do dia anterior, e
     * é lá que precisa ser achada. Pelo mesmo motivo entram as vendas de toda situação: a cobrança
     * de uma venda cancelada depois, ou de uma comanda que ficou aberta, também está no extrato, e
     * a situação volta na linha para o dono saber o que esperar dela. O status da parcela não
     * filtra, porque o cartão é lançado à mão e nasce confirmado.
     *
     * <p>O operador é o da venda, o mesmo do filtro por operador do faturamento (RF24). A ordem
     * desempata pelo id, para duas parcelas do mesmo instante saírem sempre na mesma ordem.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.LancamentoEmCartao(
                p.id, v.id, p.criadoEm, p.valor, v.usuarioId, v.status, p.nsu)
            from VendaParaRelatorio v
              join PagamentoParaRelatorio p on p.vendaId = v.id
            where p.forma = :forma
              and p.criadoEm >= :inicio
              and p.criadoEm < :fim
              and (:usuarioId is null or v.usuarioId = :usuarioId)
            order by p.criadoEm, p.id
            """)
    List<LancamentoEmCartao> parcelasLancadasEntre(@Param("forma") FormaPagamento forma,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim,
            @Param("usuarioId") UUID usuarioId);

    /**
     * Os recebimentos de fiado de uma forma lançados no intervalo, de todos os operadores ou de um
     * só, em ordem de lançamento, para a mesma conferência.
     *
     * <p>Mesmo intervalo e mesma ordem de {@link #parcelasLancadasEntre}. O operador, aqui, é o
     * dono da sessão de caixa em que o fiado entrou, e não o da venda: quem recebe pode ser outra
     * pessoa, no caixa dela, dias depois. Por isso a consulta junta
     * {@link SessaoCaixaParaRelatorio}, escrita na consulta como as outras junções.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.LancamentoEmCartao(
                r.id, v.id, r.criadoEm, r.valor, s.usuarioId, v.status, r.nsu)
            from VendaParaRelatorio v
              join RecebimentoParaRelatorio r on r.vendaId = v.id
              join SessaoCaixaParaRelatorio s on s.id = r.sessaoCaixaId
            where r.forma = :forma
              and r.criadoEm >= :inicio
              and r.criadoEm < :fim
              and (:usuarioId is null or s.usuarioId = :usuarioId)
            order by r.criadoEm, r.id
            """)
    List<LancamentoEmCartao> recebimentosLancadosEntre(@Param("forma") FormaPagamento forma,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim,
            @Param("usuarioId") UUID usuarioId);

    /**
     * As parcelas Pix lançadas no intervalo, de todos os operadores ou de um só, em ordem de
     * lançamento, para a conferência do Pix contra o extrato do banco.
     *
     * <p>Mesmo intervalo, mesma ordem, mesmo operador e todas as situações da venda de
     * {@link #parcelasLancadasEntre}, pelos mesmos motivos. A diferença é o status da parcela: o Pix
     * lançado à mão nasce confirmado, mas a cobrança integrada passa por pendente até o aviso do
     * provedor, e pode acabar recusada, expirada ou removida. A recusada fica fora, porque nela nunca
     * entrou dinheiro; a pendente entra marcada, porque o banco pode já ter o crédito que o aviso não
     * trouxe. O que diz se a parcela é integrada é a cobrança no provedor, gravada só nela.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.LancamentoEmPix(
                p.id, v.id, p.criadoEm, p.valor, v.usuarioId, v.status, v.clienteId,
                case when p.pixTxid is not null then true else false end,
                case when p.status = :pendente then true else false end)
            from VendaParaRelatorio v
              join PagamentoParaRelatorio p on p.vendaId = v.id
            where p.forma = :pix
              and p.status <> :recusado
              and p.criadoEm >= :inicio
              and p.criadoEm < :fim
              and (:usuarioId is null or v.usuarioId = :usuarioId)
            order by p.criadoEm, p.id
            """)
    List<LancamentoEmPix> parcelasPixLancadasEntre(@Param("pix") FormaPagamento pix,
            @Param("pendente") StatusPagamento pendente,
            @Param("recusado") StatusPagamento recusado,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim,
            @Param("usuarioId") UUID usuarioId);

    /**
     * Os recebimentos de fiado em Pix lançados no intervalo, para a mesma conferência, com o mesmo
     * operador de {@link #recebimentosLancadosEntre}: o dono da sessão em que o fiado entrou.
     *
     * <p>O recebimento não tem cobrança no provedor: é sempre lançado à mão, e entra confirmado.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.LancamentoEmPix(
                r.id, v.id, r.criadoEm, r.valor, s.usuarioId, v.status, v.clienteId, false, false)
            from VendaParaRelatorio v
              join RecebimentoParaRelatorio r on r.vendaId = v.id
              join SessaoCaixaParaRelatorio s on s.id = r.sessaoCaixaId
            where r.forma = :pix
              and r.criadoEm >= :inicio
              and r.criadoEm < :fim
              and (:usuarioId is null or s.usuarioId = :usuarioId)
            order by r.criadoEm, r.id
            """)
    List<LancamentoEmPix> recebimentosPixLancadosEntre(@Param("pix") FormaPagamento pix,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim,
            @Param("usuarioId") UUID usuarioId);

    /**
     * A soma e a contagem dos recebimentos de fiado lançados no intervalo, em todas as formas, para
     * o resumo mensal.
     *
     * <p><strong>O intervalo é o do recebimento</strong>, e não o da conclusão da venda: o fiado
     * vendido num mês e pago no outro entra no mês do pagamento, que é quando o dinheiro chegou. Pelo
     * mesmo motivo entra o recebimento de venda de qualquer situação. A contagem é de recebimentos,
     * e não de vendas: um fiado pago em três vezes são três.
     *
     * <p>Mesmo intervalo semiaberto e mesma junção por id das consultas de recebimento acima; o
     * isolamento vem do tenant da venda e do recebimento (RNF05). Sempre devolve uma linha, com o
     * total nulo quando não houve recebimento, como {@link #totaisEntre}.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.TotaisDeVendas(
                sum(r.valor), count(r))
            from VendaParaRelatorio v
              join RecebimentoParaRelatorio r on r.vendaId = v.id
            where r.criadoEm >= :inicio
              and r.criadoEm < :fim
            """)
    TotaisDeVendas recebimentosEntre(@Param("inicio") Instant inicio, @Param("fim") Instant fim);

    /**
     * Quando a Conta concluiu a primeira venda de um status, para o resumo da semana saber se ela já
     * vendia na semana com que se compara. Nulo quando não há nenhuma.
     */
    @Query("select min(v.concluidoEm) from VendaParaRelatorio v where v.status = :status")
    Instant primeiraConclusao(@Param("status") StatusVenda status);

    /**
     * Quanto foi vendido no fiado que ainda não está quitado, e quantos clientes devem, entre as vendas
     * de um status, de qualquer dia.
     *
     * <p>A parcela FIADO fica PENDENTE até o último recebimento, quando a venda a confirma; por isso o
     * que está em aberto é a parcela pendente, e o que já foi recebido dela sai por
     * {@link #recebidoDoFiadoEmAberto}. A venda cancelada não deve nada, e o status a deixa de fora.
     *
     * <p>Mesmo record das somas acima: aqui, a quantidade conta clientes, e não vendas.
     */
    @Query("""
            select new br.com.caixasimples.relatorios.internal.TotaisDeVendas(
                sum(p.valor), count(distinct v.clienteId))
            from VendaParaRelatorio v
              join PagamentoParaRelatorio p on p.vendaId = v.id
            where v.status = :status
              and p.forma = :fiado
              and p.status = :pendente
            """)
    TotaisDeVendas fiadoNaoQuitado(@Param("status") StatusVenda status,
            @Param("fiado") FormaPagamento fiado, @Param("pendente") StatusPagamento pendente);

    /**
     * Quanto já foi recebido das vendas de {@link #fiadoNaoQuitado}: a diferença entre as duas somas é
     * o que os clientes devem. Nulo quando nada foi recebido.
     *
     * <p>São duas consultas, e não uma, porque juntar a parcela e os recebimentos na mesma soma
     * repetiria a parcela a cada recebimento. Aqui a junção com a parcela só escolhe a venda, que tem
     * no máximo uma parcela no fiado, e por isso não repete recebimento nenhum.
     */
    @Query("""
            select sum(r.valor)
            from VendaParaRelatorio v
              join PagamentoParaRelatorio p on p.vendaId = v.id
              join RecebimentoParaRelatorio r on r.vendaId = v.id
            where v.status = :status
              and p.forma = :fiado
              and p.status = :pendente
            """)
    BigDecimal recebidoDoFiadoEmAberto(@Param("status") StatusVenda status,
            @Param("fiado") FormaPagamento fiado, @Param("pendente") StatusPagamento pendente);
}
