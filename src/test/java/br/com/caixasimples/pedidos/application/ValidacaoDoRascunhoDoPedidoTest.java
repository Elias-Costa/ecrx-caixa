package br.com.caixasimples.pedidos.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.ForaDoSchemaException;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.ItemDoPedido;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.NaoAchado;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.RascunhoDoPedido;
import java.math.BigDecimal;
import java.util.List;
import java.util.StringJoiner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ValidacaoDoRascunhoDoPedidoTest {

    private static final List<ItemDoCatalogo> CATALOGO = List.of(
            new ItemDoCatalogo("X-Bacon", "un"),
            new ItemDoCatalogo("Queijo minas", "kg"),
            new ItemDoCatalogo("Refrigerante lata", null),
            new ItemDoCatalogo("Suco de laranja", "litro"));

    /** O texto que foi ao modelo, para a conferência do trecho; os testes da quantidade não olham o aviso. */
    private static final String PEDIDO = "300g de queijo minas, 2 refrigerante lata e um suco de laranja";

    private static RascunhoDoPedido validar(String json) {
        return ValidacaoDoRascunhoDoPedido.validar(json, CATALOGO, PEDIDO);
    }

    private static ItemDoPedido unico(String itemJson) {
        RascunhoDoPedido rascunho = validar("{\"itens\": [" + itemJson + "], \"naoAchados\": []}");
        assertThat(rascunho.itens()).hasSize(1);
        return rascunho.itens().getFirst();
    }

    @Test
    @DisplayName("o item claro vem com a posição, a quantidade exata e o trecho aparado, sem pendência")
    void itemClaro() {
        ItemDoPedido item = unico("{\"item\": 2, \"quantidade\": 0.300, \"trecho\": \" 300g de queijo \"}");

        assertThat(item.posicao()).isEqualTo(2);
        assertThat(item.quantidade()).isEqualTo(new BigDecimal("0.3"));
        assertThat(item.trecho()).isEqualTo("300g de queijo");
        assertThat(item.pendencias()).isEmpty();
    }

    @Test
    @DisplayName("a quantidade inteira grande não vira notação científica")
    void quantidadeInteira() {
        ItemDoPedido item = unico("{\"item\": 1, \"quantidade\": 10, \"trecho\": \"10 xbacon\"}");

        assertThat(item.quantidade().toPlainString()).isEqualTo("10");
        assertThat(item.quantidade().toString()).isEqualTo("10");
    }

    @Test
    @DisplayName("cada quantidade que a venda recusa vem vazia, com a frase da venda")
    void quantidadeQueAVendaRecusa() {
        assertThat(unico("{\"item\": 2, \"quantidade\": 0, \"trecho\": \"queijo\"}"))
                .satisfies(item -> {
                    assertThat(item.quantidade()).isNull();
                    assertThat(item.pendencias()).containsExactly("Informe uma quantidade maior que zero.");
                });
        assertThat(unico("{\"item\": 2, \"quantidade\": -1, \"trecho\": \"queijo\"}").pendencias())
                .containsExactly("Informe uma quantidade maior que zero.");
        assertThat(unico("{\"item\": 2, \"quantidade\": 0.3333, \"trecho\": \"queijo\"}").pendencias())
                .containsExactly("Informe uma quantidade com até três casas decimais.");
        assertThat(unico("{\"item\": 2, \"quantidade\": 1000000000, \"trecho\": \"queijo\"}").pendencias())
                .containsExactly("Informe uma quantidade menor que um bilhão.");
        assertThat(unico("{\"item\": 1, \"quantidade\": 1.5, \"trecho\": \"um e meio xbacon\"}"))
                .satisfies(item -> {
                    assertThat(item.quantidade()).isNull();
                    assertThat(item.pendencias()).containsExactly(
                            "O produto X-Bacon é vendido por unidade e só aceita quantidade inteira.");
                });
        assertThat(unico("{\"item\": 3, \"quantidade\": 0.5, \"trecho\": \"meia lata\"}").pendencias())
                .as("sem unidade é vendido por unidade")
                .containsExactly("O produto Refrigerante lata é vendido por unidade e só aceita"
                        + " quantidade inteira.");
        assertThat(unico("{\"item\": 4, \"quantidade\": 1.5, \"trecho\": \"litro e meio\"}").pendencias())
                .as("outra unidade aceita fração").isEmpty();
    }

    @Test
    @DisplayName("a quantidade que o modelo não converteu vem vazia e pede para informar")
    void quantidadeNula() {
        ItemDoPedido item = unico("{\"item\": 2, \"quantidade\": null, \"trecho\": \"um pedaço de queijo\"}");

        assertThat(item.quantidade()).isNull();
        assertThat(item.pendencias()).containsExactly("Informe a quantidade.");
        assertThat(unico("{\"item\": 2, \"quantidade\": \"dois\", \"trecho\": \"queijo\"}").pendencias())
                .containsExactly("Informe a quantidade.");
    }

    @Test
    @DisplayName("o número fora da lista, quebrado ou ausente vira não achado com o trecho")
    void numeroForaDaLista() {
        RascunhoDoPedido rascunho = validar("""
                {"itens": [
                  {"item": 0, "quantidade": 1, "trecho": "um misto"},
                  {"item": 5, "quantidade": 1, "trecho": "uma coxinha"},
                  {"item": 1.5, "quantidade": 1, "trecho": "um x-tudo"},
                  {"item": "1", "quantidade": 1, "trecho": "um x-salada"},
                  {"quantidade": 1, "trecho": "um bauru"},
                  {"item": 99, "quantidade": 1},
                  {"item": 1.0, "quantidade": 2, "trecho": "2 xbacon"}
                ], "naoAchados": [{"trecho": "pastel de palmito"}]}""");

        assertThat(rascunho.itens()).extracting(ItemDoPedido::posicao).containsExactly(1);
        assertThat(rascunho.naoAchados()).extracting(NaoAchado::trecho).containsExactly("um misto",
                "uma coxinha", "um x-tudo", "um x-salada", "um bauru", "pastel de palmito");
    }

    @Test
    @DisplayName("o não achado sem trecho e o item que não é objeto somem, porque não há o que mostrar")
    void semTrecho() {
        RascunhoDoPedido rascunho = validar("""
                {"itens": ["xbacon", null, {"item": 1, "quantidade": 1, "trecho": "xbacon"}],
                 "naoAchados": [{"trecho": "  "}, {}, 3]}""");

        assertThat(rascunho.itens()).hasSize(1);
        assertThat(rascunho.naoAchados()).isEmpty();
    }

    @Test
    @DisplayName("o item sem trecho fica, com o trecho vazio")
    void itemSemTrecho() {
        assertThat(unico("{\"item\": 1, \"quantidade\": 1}").trecho()).isEmpty();
    }

    @Test
    @DisplayName("a falta da lista de não achados não recusa a leitura")
    void semNaoAchados() {
        RascunhoDoPedido rascunho = validar("{\"itens\": [{\"item\": 1, \"quantidade\": 1, \"trecho\": \"x\"}]}");

        assertThat(rascunho.itens()).hasSize(1);
        assertThat(rascunho.naoAchados()).isEmpty();
    }

    @Test
    @DisplayName("cinquenta itens marcam o limite; o que passa deles é cortado")
    void limiteDosItens() {
        RascunhoDoPedido rascunho = validar("{\"itens\": " + itens(51) + ", \"naoAchados\": []}");

        assertThat(rascunho.itens()).hasSize(50);
        assertThat(rascunho.limiteAtingido()).isTrue();
        assertThat(validar("{\"itens\": " + itens(49) + ", \"naoAchados\": []}").limiteAtingido()).isFalse();
    }

    @Test
    @DisplayName("cinquenta não achados também marcam o limite")
    void limiteDosNaoAchados() {
        StringJoiner naoAchados = new StringJoiner(", ", "[", "]");
        for (int indice = 0; indice < 50; indice++) {
            naoAchados.add("{\"trecho\": \"item " + indice + "\"}");
        }
        RascunhoDoPedido rascunho = validar("{\"itens\": [], \"naoAchados\": " + naoAchados + "}");

        assertThat(rascunho.naoAchados()).hasSize(50);
        assertThat(rascunho.limiteAtingido()).isTrue();
    }

    @Test
    @DisplayName("a resposta que não é JSON ou não tem a lista de itens é recusada inteira, sem o conteúdo no diagnóstico")
    void foraDoSchema() {
        assertThatExceptionOfType(ForaDoSchemaException.class)
                .isThrownBy(() -> validar("2 xbacon e uma coca"))
                .withMessage("a resposta do modelo nao e JSON");
        assertThatExceptionOfType(ForaDoSchemaException.class)
                .isThrownBy(() -> validar("{\"pedido\": \"2 xbacon\"}"))
                .withMessage("a resposta do modelo nao tem a lista de itens");
        assertThatExceptionOfType(ForaDoSchemaException.class)
                .isThrownBy(() -> validar("[]"))
                .withMessage("a resposta do modelo nao tem a lista de itens");
        assertThatExceptionOfType(ForaDoSchemaException.class)
                .isThrownBy(() -> validar(null));
    }

    @Test
    @DisplayName("o trecho copiado do pedido, parecido com o nome do item, vem sem aviso")
    void trechoCopiado() {
        assertThat(unico("{\"item\": 2, \"quantidade\": 0.3, \"trecho\": \"300g de Queijo\"}").avisos())
                .isEmpty();
        assertThat(unico("{\"item\": 3, \"quantidade\": 2, \"trecho\": \"2 refrigerante lata\"}").avisos())
                .isEmpty();
    }

    @Test
    @DisplayName("o trecho inventado leva o aviso sem mexer na quantidade nem nas pendências")
    void avisoNaoEPendencia() {
        ItemDoPedido item = unico("{\"item\": 4, \"quantidade\": 1, \"trecho\": \"suco de laranja natural\"}");

        assertThat(item.quantidade()).isEqualByComparingTo("1");
        assertThat(item.pendencias()).isEmpty();
        assertThat(item.avisos()).containsExactly("O trecho não está assim no pedido.");
    }

    @Test
    @DisplayName("o item trocado leva o aviso do nome, e a pendência da quantidade continua ao lado")
    void avisoComPendencia() {
        ItemDoPedido item = unico("{\"item\": 1, \"quantidade\": 0.3, \"trecho\": \"300g de queijo\"}");

        assertThat(item.quantidade()).isNull();
        assertThat(item.pendencias()).containsExactly(
                "O produto X-Bacon é vendido por unidade e só aceita quantidade inteira.");
        assertThat(item.avisos()).containsExactly("O trecho não se parece com o nome do item.");
    }

    @Test
    @DisplayName("o item sem trecho leva o aviso do nome, porque nada o confirma")
    void semTrechoComAviso() {
        assertThat(unico("{\"item\": 2, \"quantidade\": 1}").avisos())
                .containsExactly("O trecho não se parece com o nome do item.");
    }

    private static String itens(int quantos) {
        StringJoiner itens = new StringJoiner(", ", "[", "]");
        for (int indice = 0; indice < quantos; indice++) {
            itens.add("{\"item\": 1, \"quantidade\": 1, \"trecho\": \"xbacon " + indice + "\"}");
        }
        return itens.toString();
    }
}
