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
import org.junit.jupiter.params.provider.CsvSource;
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

    @Test
    @DisplayName("o tamanho do trecho sem valor igual ao do nome dá o terceiro aviso, com o tamanho do pedido")
    void tamanhoDoTrecho() {
        assertThat(avisos("1 ketchup 400 g", "ketchup 400 g", "Ketchup 200 g"))
                .containsExactly("O pedido traz outro tamanho: 400 g.");
    }

    @Test
    @DisplayName("o trecho sem tamanho é comparado pelo pedaço do pedido de onde veio")
    void tamanhoDoPedaco() {
        assertThat(avisos("1 ketchup 400 g\n1 maionese 500 g", "ketchup", "Ketchup 200 g"))
                .containsExactly("O pedido traz outro tamanho: 400 g.");
        assertThat(avisos("1 ketchup 400 g, 1 maionese 500 g", "maionese", "Maionese 500 g")).isEmpty();
    }

    @ParameterizedTest(name = "{1} e {2}")
    @CsvSource(delimiter = '|', value = {
            "1 arroz 5kg | arroz 5kg | Arroz 5 kg",
            "2 guaraná 2l | guaraná 2l | Guaraná 2 litros",
            "1 leite 1,5 l | leite 1,5 l | Leite 1500 ml",
            "1 leite 1.5 L | leite 1.5 L | Leite 1500 ml",
            "1 queijo 500 gr | queijo 500 gr | Queijo 500 g",
            "1 feijão 1 quilo | feijão 1 quilo | Feijão 1000 g",
            "1 farinha 2 quilos | farinha 2 quilos | Farinha 2000 gramas",
            "1 suco 1 lt | suco 1 lt | Suco 1000 ml"})
    @DisplayName("o mesmo tamanho escrito de outro jeito não dá aviso")
    void mesmoTamanho(String pedido, String trecho, String nomeDoItem) {
        assertThat(avisos(pedido, trecho, nomeDoItem)).isEmpty();
    }

    @Test
    @DisplayName("sem tamanho de um dos lados na mesma dimensão, a terceira regra não diz nada")
    void semTamanhoDeUmLado() {
        assertThat(avisos("1 tempero 500 g", "tempero 500 g", "Tempero pronto completo")).isEmpty();
        assertThat(avisos("2 sardinha em lata", "sardinha", "Sardinha em lata 125 g")).isEmpty();
        assertThat(avisos("1 sorvete 1 litro", "sorvete 1 litro", "Sorvete 500 g")).isEmpty();
    }

    @Test
    @DisplayName("rolo, lata e gelo não são tamanho")
    void naoETamanho() {
        assertThat(avisos("1 papel higiênico 12 rolos", "papel higiênico 12 rolos", "Papel higiênico 4 rolos"))
                .isEmpty();
        assertThat(avisos("2 lata de cerveja", "lata de cerveja", "Cerveja lata 350 ml")).isEmpty();
        assertThat(avisos("2 gelo", "2 gelo", "Gelo 2 kg")).isEmpty();
    }

    @Test
    @DisplayName("um valor igual entre vários basta, e os diferentes saem ligados por ou, sem repetir")
    void variosTamanhos() {
        assertThat(avisos("1 refrigerante 2 litros ou 1 litro", "refrigerante 2 litros ou 1 litro",
                "Refrigerante 1 litro")).isEmpty();
        assertThat(avisos("1 refrigerante 2 litros ou 600 ml", "refrigerante 2 litros ou 600 ml ou 2 litros",
                "Refrigerante 1 litro")).containsExactly("O pedido traz outro tamanho: 2 litros ou 600 ml.");
    }

    @Test
    @DisplayName("o trecho com tamanho não é comparado pelo pedaço, mesmo diferente dele")
    void trechoComTamanhoVale() {
        assertThat(avisos("1 ketchup 400 g", "ketchup 200 g", "Ketchup 200 g")).isEmpty();
    }

    @Test
    @DisplayName("no empate de palavras entre dois pedaços, vale o primeiro do pedido")
    void empateDePedacos() {
        assertThat(avisos("1 sal refinado 1 kg\n1 manteiga 200 g", "manteiga sem sal", "Manteiga sem sal 200 g"))
                .containsExactly(FORA_DO_PEDIDO, "O pedido traz outro tamanho: 1 kg.");
    }

    @Test
    @DisplayName("sem pedaço com palavra do trecho, a terceira regra não diz nada")
    void semPedaco() {
        assertThat(avisos("1 ketchup 400 g", "mostarda", "Mostarda 200 g")).containsExactly(FORA_DO_PEDIDO);
    }

    @Test
    @DisplayName("a citação do tamanho sai em minúsculas e com um espaço só")
    void citacao() {
        assertThat(avisos("1 REFRIGERANTE 2 LITROS", "refrigerante", "Refrigerante 1 litro"))
                .containsExactly("O pedido traz outro tamanho: 2 litros.");
        assertThat(avisos("1 ketchup 400 \t G", "ketchup", "Ketchup 200 g"))
                .containsExactly("O pedido traz outro tamanho: 400 g.");
    }

    @Test
    @DisplayName("o trecho que falha nas três regras leva os três avisos, na ordem das regras")
    void tresRegras() {
        assertThat(avisos("1 saco de lixo 50 litros", "saco de lixo 50 litros preto", "Detergente 500 ml"))
                .containsExactly(FORA_DO_PEDIDO, DIFERENTE_DO_ITEM, "O pedido traz outro tamanho: 50 litros.");
    }
}
