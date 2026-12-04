package br.com.caixasimples.pedidos;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Prende a cópia do corte do catálogo que o eval usa aos mesmos casos que prendem o corte do aplicativo.
 * O arquivo mora ao lado do corte, em {@code frontend/}, porque o teste do aplicativo também roda na
 * construção da imagem, que só tem essa pasta.
 */
class SelecaoDoCatalogoTest {

    private static final Path CASOS = Path.of("frontend", "src", "telas", "catalogoDoPedido.casos.json");

    private static JsonNode casos() {
        return JsonMapper.builder().build().readTree(CASOS.toFile());
    }

    static Stream<Arguments> grafias() {
        List<Arguments> grafias = new ArrayList<>();
        for (JsonNode caso : casos().path("grafias")) {
            grafias.add(Arguments.of(caso.path("troca").asString(), caso.path("palavra").asString(),
                    caso.path("grafia").asString()));
        }
        return grafias.stream();
    }

    static Stream<Arguments> cortes() {
        List<Arguments> cortes = new ArrayList<>();
        for (JsonNode caso : casos().path("cortes")) {
            cortes.add(Arguments.of(caso.path("caso").asString(), caso));
        }
        return cortes.stream();
    }

    @ParameterizedTest(name = "{0}: {1} vira {2}")
    @MethodSource("grafias")
    void grafiaSimplificada(String troca, String palavra, String grafia) {
        assertThat(SelecaoDoCatalogo.grafiaSimplificada(palavra)).as(troca).isEqualTo(grafia);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cortes")
    void corte(String descricao, JsonNode caso) {
        List<ItemDoCatalogo> catalogo = new ArrayList<>();
        for (JsonNode nome : caso.path("catalogo")) {
            catalogo.add(new ItemDoCatalogo(nome.asString(), "un"));
        }

        List<ItemDoCatalogo> enviados = SelecaoDoCatalogo.comoOAplicativo(catalogo,
                caso.path("pedido").asString(), caso.path("maximo").asInt());

        assertThat(enviados).extracting(ItemDoCatalogo::nome)
                .containsExactlyElementsOf(textos(caso.path("enviados")));
        assertThat(enviados.size() < catalogo.size()).isEqualTo(caso.path("cortado").asBoolean());
    }

    @Test
    void osCasosExistem() {
        assertThat(casos().path("grafias")).isNotEmpty();
        assertThat(casos().path("cortes")).isNotEmpty();
    }

    private static List<String> textos(JsonNode lista) {
        List<String> textos = new ArrayList<>();
        for (JsonNode texto : lista) {
            textos.add(texto.asString());
        }
        return textos;
    }
}
