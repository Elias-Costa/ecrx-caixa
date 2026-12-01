package br.com.caixasimples.importacao.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.ForaDoSchemaException;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.ItemDoRascunho;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.Rascunho;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.TipoDoItem;
import java.math.BigDecimal;
import java.util.StringJoiner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ValidacaoDoRascunhoTest {

    private static ItemDoRascunho unico(String itemJson) {
        Rascunho rascunho = ValidacaoDoRascunho.validar("{\"itens\": [" + itemJson + "]}");
        assertThat(rascunho.itens()).hasSize(1);
        return rascunho.itens().getFirst();
    }

    @Test
    @DisplayName("o item claro vem sem pendência nem aviso, com o preço em duas casas exatas")
    void itemClaro() {
        ItemDoRascunho item = unico("""
                {"nome": "  Café coado ", "preco": 12.9, "unidade": "un", "categoria": "Bebidas",
                 "tipo": "PRODUTO"}""");

        assertThat(item.nome()).isEqualTo("Café coado");
        assertThat(item.preco()).isEqualTo(new BigDecimal("12.90"));
        assertThat(item.unidade()).isEqualTo("un");
        assertThat(item.categoria()).isEqualTo("Bebidas");
        assertThat(item.tipo()).isEqualTo(TipoDoItem.PRODUTO);
        assertThat(item.pendencias()).isEmpty();
        assertThat(item.avisos()).isEmpty();
    }

    @Test
    @DisplayName("o preço com muitas casas no JSON não ganha nem perde centavo na leitura")
    void precoExato() {
        assertThat(unico("{\"nome\": \"Bolo\", \"preco\": 0.30, \"tipo\": \"PRODUTO\"}").preco())
                .isEqualTo(new BigDecimal("0.30"));
        assertThat(unico("{\"nome\": \"Bolo\", \"preco\": 1234567890.10, \"tipo\": \"PRODUTO\"}")
                .preco()).isEqualTo(new BigDecimal("1234567890.10"));
    }

    @Test
    @DisplayName("preço zero passa, como no cadastro, mas vem com aviso")
    void precoZeroComAviso() {
        ItemDoRascunho item = unico("{\"nome\": \"Água da casa\", \"preco\": 0, \"tipo\": \"PRODUTO\"}");

        assertThat(item.preco()).isEqualTo(new BigDecimal("0.00"));
        assertThat(item.pendencias()).isEmpty();
        assertThat(item.avisos()).containsExactly(
                "Preço zero. Confira se o item é cortesia ou se faltou o preço.");
    }

    @Test
    @DisplayName("sem preço, negativo, com três casas ou grande demais: preço vazio e pendência")
    void precoQueNaoServe() {
        assertThat(unico("{\"nome\": \"Suco\", \"preco\": null, \"tipo\": \"PRODUTO\"}"))
                .satisfies(item -> {
                    assertThat(item.preco()).isNull();
                    assertThat(item.pendencias()).containsExactly("Sem preço legível. Informe o preço.");
                });
        assertThat(unico("{\"nome\": \"Suco\", \"preco\": \"8,00\", \"tipo\": \"PRODUTO\"}").preco())
                .as("preço escrito como texto não é número").isNull();
        assertThat(unico("{\"nome\": \"Suco\", \"preco\": -3, \"tipo\": \"PRODUTO\"}").pendencias())
                .containsExactly("O preço lido é negativo. Informe o preço.");
        assertThat(unico("{\"nome\": \"Suco\", \"preco\": 8.999, \"tipo\": \"PRODUTO\"}"))
                .satisfies(item -> {
                    assertThat(item.preco()).as("nunca arredonda").isNull();
                    assertThat(item.pendencias())
                            .containsExactly("O preço lido tem mais de duas casas decimais. Informe o preço.");
                });
        assertThat(unico("{\"nome\": \"Suco\", \"preco\": 12345678901, \"tipo\": \"PRODUTO\"}")
                .pendencias()).containsExactly("O preço lido é grande demais. Informe o preço.");
    }

    @Test
    @DisplayName("texto acima do limite do cadastro vem com a pendência e o tamanho, sem corte")
    void textoLongo() {
        String nome = "N".repeat(121);
        String categoria = "C".repeat(61);
        String unidade = "U".repeat(61);
        ItemDoRascunho item = unico("{\"nome\": \"" + nome + "\", \"preco\": 1, \"unidade\": \""
                + unidade + "\", \"categoria\": \"" + categoria + "\", \"tipo\": \"PRODUTO\"}");

        assertThat(item.nome()).isEqualTo(nome);
        assertThat(item.pendencias()).containsExactly(
                "O nome tem 121 caracteres; o limite é 120.",
                "A categoria tem 61 caracteres; o limite é 60.",
                "A unidade tem 61 caracteres; o limite é 60.");
    }

    @Test
    @DisplayName("o item sem nome some; texto em branco vira ausência; tipo estranho vira produto com aviso")
    void toleranciaPorCampo() {
        Rascunho rascunho = ValidacaoDoRascunho.validar("""
                {"itens": [
                  {"nome": "  ", "preco": 3, "tipo": "PRODUTO"},
                  {"preco": 3, "tipo": "PRODUTO"},
                  "uma frase solta",
                  {"nome": "Corte masculino", "preco": 35, "unidade": " ", "categoria": "",
                   "tipo": "SERVICO"},
                  {"nome": "Brinde", "preco": 1, "tipo": "OUTRO"}
                ]}""");

        assertThat(rascunho.itens()).extracting(ItemDoRascunho::nome)
                .containsExactly("Corte masculino", "Brinde");
        assertThat(rascunho.itens().get(0).tipo()).isEqualTo(TipoDoItem.SERVICO);
        assertThat(rascunho.itens().get(0).unidade()).isNull();
        assertThat(rascunho.itens().get(0).categoria()).isNull();
        assertThat(rascunho.itens().get(1).tipo()).isEqualTo(TipoDoItem.PRODUTO);
        assertThat(rascunho.itens().get(1).avisos()).containsExactly("Confira se é produto ou serviço.");
        assertThat(rascunho.limiteAtingido()).isFalse();
    }

    @Test
    @DisplayName("mais de cem itens: ficam os cem primeiros, e o rascunho diz que o limite foi atingido")
    void cortaEmCem() {
        StringJoiner itens = new StringJoiner(",", "{\"itens\": [", "]}");
        for (int numero = 1; numero <= 130; numero++) {
            itens.add("{\"nome\": \"Item " + numero + "\", \"preco\": 1, \"tipo\": \"PRODUTO\"}");
        }

        Rascunho rascunho = ValidacaoDoRascunho.validar(itens.toString());

        assertThat(rascunho.itens()).hasSize(100);
        assertThat(rascunho.itens().getLast().nome()).isEqualTo("Item 100");
        assertThat(rascunho.limiteAtingido()).isTrue();
    }

    @Test
    @DisplayName("resposta que não é JSON ou não tem a lista de itens é recusada inteira")
    void foraDoSchema() {
        assertThatExceptionOfType(ForaDoSchemaException.class)
                .isThrownBy(() -> ValidacaoDoRascunho.validar("Aqui está o cardápio: café 5 reais"));
        assertThatExceptionOfType(ForaDoSchemaException.class)
                .isThrownBy(() -> ValidacaoDoRascunho.validar("{\"produtos\": []}"));
        assertThatExceptionOfType(ForaDoSchemaException.class)
                .isThrownBy(() -> ValidacaoDoRascunho.validar("{\"itens\": {}}"));
        assertThatExceptionOfType(ForaDoSchemaException.class)
                .isThrownBy(() -> ValidacaoDoRascunho.validar(null));
        assertThat(ValidacaoDoRascunho.validar("{\"itens\": []}").itens()).isEmpty();
    }
}
