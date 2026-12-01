package br.com.caixasimples.importacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.contas.AutenticadorDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.ItemDoRascunho;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/**
 * As regras de campo do rascunho são uma cópia das do cadastro de Produto, porque a raiz fica escondida
 * do módulo de importação. Este teste prende a cópia ao original: cada valor de borda passa pela
 * validação do rascunho e pela rota de cadastro que o aplicativo usa depois da revisão, e as duas têm de
 * concordar. O item sem pendência entra; o que tem pendência é recusado pelo cadastro com o mesmo valor.
 */
class ContratoDoRascunhoComOCadastroTest extends TesteDeIntegracao {

    private static final String SENHA = "uma senha longa de teste";

    @Autowired private MockMvc http;
    @Autowired private ObjectMapper json;
    @Autowired private CriadorDeContaDeTeste criador;
    @Autowired private AutenticadorDeTeste autenticador;

    /** Um caso de borda: o item como o modelo o escreveria. */
    private record Caso(String descricao, Map<String, Object> item) {
    }

    @Test
    @DisplayName("o que o rascunho aceita o cadastro grava, e o que o rascunho marca como pendência o cadastro recusa")
    void validacaoConcordaComOCadastro() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        RequestPostProcessor comoAdmin = autenticador.como(conta);

        List<Caso> casos = List.of(
                new Caso("preço zero", item("Água da casa", 0, null, null, "PRODUTO")),
                new Caso("preço comum", item("Café coado", 12.9, "un", "Bebidas", "PRODUTO")),
                new Caso("preço com dez dígitos inteiros",
                        item("Máquina", new BigDecimal("1234567890.10"), null, null, "PRODUTO")),
                new Caso("serviço", item("Corte masculino", 35, "hora", "Cabelo", "SERVICO")),
                new Caso("nome no limite", item("N".repeat(120), 1, null, null, "PRODUTO")),
                new Caso("categoria e unidade no limite",
                        item("Bolo", 1, "U".repeat(60), "C".repeat(60), "PRODUTO")),
                new Caso("nome acima do limite", item("N".repeat(121), 1, null, null, "PRODUTO")),
                new Caso("categoria acima do limite", item("Bolo", 1, null, "C".repeat(61), "PRODUTO")),
                new Caso("unidade acima do limite", item("Bolo", 1, "U".repeat(61), null, "PRODUTO")),
                new Caso("preço negativo", item("Bolo", -3, null, null, "PRODUTO")),
                new Caso("preço com três casas",
                        item("Bolo", new BigDecimal("8.999"), null, null, "PRODUTO")),
                new Caso("preço com onze dígitos inteiros",
                        item("Bolo", new BigDecimal("12345678901"), null, null, "PRODUTO")),
                new Caso("sem preço", item("Bolo", null, null, null, "PRODUTO")));

        for (Caso caso : casos) {
            ItemDoRascunho lido = ValidacaoDoRascunho.validar(
                    json.writeValueAsString(Map.of("itens", List.of(caso.item())))).itens().getFirst();
            int status = http.perform(post("/api/produtos").with(comoAdmin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(pedidoDeCadastro(caso.item()))))
                    .andReturn().getResponse().getStatus();

            if (lido.pendencias().isEmpty()) {
                assertThat(status).as("%s: o rascunho aceita, o cadastro precisa gravar", caso.descricao())
                        .isEqualTo(201);
            } else {
                assertThat(status).as("%s: o rascunho marca pendência, o cadastro precisa recusar",
                        caso.descricao()).isEqualTo(400);
            }
        }
    }

    private static Map<String, Object> item(String nome, Object preco, String unidade,
            String categoria, String tipo) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("nome", nome);
        item.put("preco", preco);
        item.put("unidade", unidade);
        item.put("categoria", categoria);
        item.put("tipo", tipo);
        return item;
    }

    /** O pedido que o aplicativo manda ao cadastrar um item revisado, com o valor como foi lido. */
    private static Map<String, Object> pedidoDeCadastro(Map<String, Object> item) {
        Map<String, Object> pedido = new LinkedHashMap<>(item);
        pedido.put("atributos", Map.of());
        return pedido;
    }
}
