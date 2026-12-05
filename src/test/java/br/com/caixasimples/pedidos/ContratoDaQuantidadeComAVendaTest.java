package br.com.caixasimples.pedidos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.cadastro.TipoProduto;
import br.com.caixasimples.cadastro.application.ProdutoService;
import br.com.caixasimples.cadastro.application.ProdutoService.DadosDoProduto;
import br.com.caixasimples.caixa.application.SessaoCaixaService;
import br.com.caixasimples.contas.AutenticadorDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.ItemDoPedido;
import br.com.caixasimples.shared.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/**
 * As regras da quantidade no rascunho do pedido são uma cópia das do item da venda, porque o agregado
 * fica escondido do módulo de pedidos. Este teste prende a cópia ao original: cada valor de borda passa
 * pela validação do rascunho e pela rota que lança o item na venda, e as duas têm de concordar. A
 * quantidade sem pendência entra; a que tem pendência é recusada pela venda, com a mesma frase.
 */
class ContratoDaQuantidadeComAVendaTest extends TesteDeIntegracao {

    private static final String SENHA = "uma senha longa de teste";

    @Autowired private MockMvc http;
    @Autowired private ObjectMapper json;
    @Autowired private CriadorDeContaDeTeste criador;
    @Autowired private AutenticadorDeTeste autenticador;
    @Autowired private ProdutoService produtos;
    @Autowired private SessaoCaixaService caixa;

    /** Um caso de borda: a unidade do produto e a quantidade como o modelo a escreveria. */
    private record Caso(String unidade, String quantidade) {
    }

    @Test
    @DisplayName("o que o rascunho aceita a venda lança, e o que o rascunho marca como pendência a venda recusa com a mesma frase")
    void validacaoConcordaComAVenda() throws Exception {
        ContaCriada conta = criador.criar("Mercearia Aurora", SENHA);
        RequestPostProcessor comoAdmin = autenticador.como(conta);
        UUID sessao = conta.comoUsuario(() -> caixa.abrir(Money.ZERO));

        List<Caso> casos = List.of(
                new Caso("un", "2"),
                new Caso("un", "1.5"),
                new Caso("UN ", "1.5"),
                new Caso(null, "3"),
                new Caso(null, "0.5"),
                new Caso("kg", "0.3"),
                new Caso("kg", "0.333"),
                new Caso("kg", "0.3333"),
                new Caso("kg", "0"),
                new Caso("kg", "-1"),
                new Caso("kg", "999999999.999"),
                new Caso("kg", "1000000000"),
                new Caso("unid", "1.5"),
                new Caso("litro", "1.25"));

        for (Caso caso : casos) {
            String nome = "Item em " + caso.unidade() + " " + UUID.randomUUID();
            UUID produto = conta.comoUsuario(() -> produtos.cadastrar(TipoProduto.PRODUTO,
                    new DadosDoProduto(nome, Money.de("0.01"), null, null, caso.unidade(), Map.of())));
            ItemDoPedido lido = ValidacaoDoRascunhoDoPedido.validar("{\"itens\": [{\"item\": 1,"
                    + " \"quantidade\": " + caso.quantidade() + ", \"trecho\": \"pedido\"}],"
                    + " \"naoAchados\": []}", List.of(new ItemDoCatalogo(nome, caso.unidade())),
                    "pedido").itens().getFirst();

            UUID venda = criarVenda(comoAdmin, sessao);
            MvcResult lancado = http.perform(post("/api/vendas/{id}/itens", venda).with(comoAdmin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"produtoId\":\"" + produto + "\",\"quantidade\":" + caso.quantidade()
                                    + ",\"desconto\":0}"))
                    .andReturn();

            String descricao = caso.quantidade() + " em " + caso.unidade();
            if (lido.pendencias().isEmpty()) {
                assertThat(lido.quantidade()).as(descricao)
                        .isEqualByComparingTo(new BigDecimal(caso.quantidade()));
                assertThat(lancado.getResponse().getStatus())
                        .as("%s: o rascunho aceita, a venda precisa lançar", descricao).isEqualTo(201);
            } else {
                assertThat(lancado.getResponse().getStatus())
                        .as("%s: o rascunho marca pendência, a venda precisa recusar", descricao)
                        .isEqualTo(400);
                assertThat(json.readTree(lancado.getResponse().getContentAsString()).path("detail")
                        .asString()).as("%s: a mesma frase", descricao)
                        .isEqualTo(lido.pendencias().getFirst());
            }
        }
    }

    private UUID criarVenda(RequestPostProcessor usuario, UUID sessao) throws Exception {
        String resposta = http.perform(post("/api/vendas").with(usuario)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessaoCaixaId\":\"" + sessao + "\"}"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(resposta).path("id").asString());
    }
}
