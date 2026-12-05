package br.com.caixasimples.pedidos.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ConferenciaDoTrechoTest {

    /**
     * Os casos da grafia moram ao lado do corte do catálogo, no aplicativo, que usa a mesma grafia; o teste
     * de lá lê o mesmo arquivo, e mudar uma cópia sem a outra quebra um dos dois.
     */
    private static final Path CASOS = Path.of("frontend", "src", "telas", "catalogoDoPedido.casos.json");

    private static final String FORA_DO_PEDIDO = "O trecho não está assim no pedido.";
    private static final String DIFERENTE_DO_ITEM = "O trecho não se parece com o nome do item.";

    static Stream<Arguments> grafias() {
        List<Arguments> grafias = new ArrayList<>();
        for (JsonNode caso : JsonMapper.builder().build().readTree(CASOS.toFile()).path("grafias")) {
            grafias.add(Arguments.of(caso.path("troca").asString(), caso.path("palavra").asString(),
                    caso.path("grafia").asString()));
        }
        return grafias.stream();
    }

    private static List<String> avisos(String pedido, String trecho, String nomeDoItem) {
        return ConferenciaDoTrecho.doPedido(pedido).avisos(trecho, nomeDoItem);
    }

    @ParameterizedTest(name = "{0}: {1} vira {2}")
    @MethodSource("grafias")
    @DisplayName("a grafia simplificada do servidor é a do aplicativo")
    void grafiaSimplificada(String troca, String palavra, String grafia) {
        assertThat(ConferenciaDoTrecho.grafiaSimplificada(palavra)).as(troca).isEqualTo(grafia);
    }

    @Test
    @DisplayName("os casos da grafia existem")
    void osCasosExistem() {
        assertThat(grafias()).isNotEmpty();
    }

    @Test
    @DisplayName("o trecho copiado do pedido e parecido com o nome do item passa sem aviso")
    void trechoCopiado() {
        assertThat(avisos("Boa tarde! 3 feijão carioca 1 kg e 2 café em pó 500 g", "feijão carioca",
                "Feijão carioca 1 kg")).isEmpty();
    }

    @Test
    @DisplayName("a palavra que o pedido não tem dá o primeiro aviso, mesmo com o nome parecido")
    void palavraForaDoPedido() {
        assertThat(avisos("4 macarrão espaguete 500 g", "macarrão espaguete com ovos",
                "Macarrão espaguete com ovos 500 g")).containsExactly(FORA_DO_PEDIDO);
    }

    @Test
    @DisplayName("o trecho do pedido sem palavra parecida com o nome dá o segundo aviso")
    void nomeDiferente() {
        assertThat(avisos("1 açúcar cristal 5 kg", "açúcar cristal", "Molho tártaro 150 ml"))
                .containsExactly(DIFERENTE_DO_ITEM);
    }

    @Test
    @DisplayName("o trecho que falha nas duas regras leva os dois avisos, na ordem das regras")
    void duasRegras() {
        assertThat(avisos("1 saco de lixo 50 litros", "saco de lixo 50 litros preto",
                "Batata chips palha 100 g")).containsExactly(FORA_DO_PEDIDO, DIFERENTE_DO_ITEM);
    }

    @Test
    @DisplayName("a abreviação colada não começa como nenhuma palavra do nome e leva aviso")
    void abreviacaoColada() {
        assertThat(avisos("2 xbacon sem cebola", "2 xbacon sem cebola", "X-Bacon"))
                .containsExactly(DIFERENTE_DO_ITEM);
    }

    @Test
    @DisplayName("o número e a palavra de menos de três caracteres não contam nas duas regras")
    void numeroEPalavraCurta() {
        assertThat(avisos("2 leite integral 1 litro", "12 de leite", "Leite integral 1 litro")).isEmpty();
        assertThat(avisos("1 pé de moleque", "pé", "Pé de moleque")).containsExactly(DIFERENTE_DO_ITEM);
        assertThat(avisos("500 g", "500 g", "Café em pó 500 g")).containsExactly(DIFERENTE_DO_ITEM);
    }

    @Test
    @DisplayName("acento e maiúscula não contam, e o hífen separa palavras")
    void acentoMaiusculaEHifen() {
        assertThat(avisos("1 ACUCAR CRISTAL", "Açúcar cristal", "Açúcar cristal 5 kg")).isEmpty();
        assertThat(avisos("um cachorro quente completo", "cachorro-quente completo",
                "Cachorro-quente completo")).isEmpty();
    }

    @Test
    @DisplayName("a palavra é inteira: o pedaço de uma palavra do pedido não está no pedido")
    void palavraInteira() {
        assertThat(avisos("2 misto quente", "mist", "Misto quente")).containsExactly(FORA_DO_PEDIDO);
    }

    @Test
    @DisplayName("o erro de digitação no começo acha o nome pela grafia simplificada")
    void pelaGrafia() {
        assertThat(avisos("1 kg de sebola e 1 xuxu", "1 kg de sebola", "Cebola")).isEmpty();
        assertThat(avisos("1 kg de sebola e 1 xuxu", "1 xuxu", "Chuchu")).isEmpty();
    }

    @Test
    @DisplayName("o trecho vazio, ou só de número e palavra curta, não confirma o item")
    void trechoSemPalavra() {
        assertThat(avisos("2 xbacon", "", "X-Bacon")).containsExactly(DIFERENTE_DO_ITEM);
        assertThat(avisos("2 xbacon", null, "X-Bacon")).containsExactly(DIFERENTE_DO_ITEM);
        assertThat(avisos("2 x 1", "2 x 1", "X-Bacon")).containsExactly(DIFERENTE_DO_ITEM);
    }
}
