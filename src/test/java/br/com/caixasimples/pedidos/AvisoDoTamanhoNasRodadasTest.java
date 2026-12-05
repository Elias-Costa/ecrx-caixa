package br.com.caixasimples.pedidos;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.caixasimples.pedidos.application.ConferenciaDoTrecho;
import br.com.caixasimples.pedidos.application.RemocaoDeContato;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O aviso do tamanho sobre as leituras que o motivaram: os itens que o modelo local leu nas três rodadas de
 * 2026-12-04 com o máximo de 300 itens do catálogo, o que o aparelho manda. Nelas o modelo trocou o tamanho
 * do item com o trecho copiado do pedido, ou deixou o tamanho fora do trecho, e as duas primeiras regras do
 * aviso não pegavam a troca. A regra do tamanho foi escolhida porque pegou 25 dos 102 itens errados dessas
 * rodadas e nenhum dos 178 certos; este teste prende os dois números.
 *
 * <p>Os rascunhos são os guardados nos resultados versionados, e não uma cópia, porque o eval não
 * sobrescreve o resultado de um dia: grava a rodada seguinte com outro sufixo. A rodada do mesmo dia com 450
 * itens fica de fora, porque mediu outro máximo. Certo é o lido com o nome de um esperado, cada esperado
 * casando um lido só, como o eval conta; na consulta, que não tem item no gabarito, todo lido conta como
 * errado.
 */
class AvisoDoTamanhoNasRodadasTest {

    private static final Path EVAL = Path.of("eval", "pedido");

    private static final List<String> RODADAS = List.of(
            "2026-12-04-ollama_ministral-3_3b.json",
            "2026-12-04-ollama_ministral-3_3b-catalogo-300.json",
            "2026-12-04-ollama_ministral-3_3b-catalogo-300-2.json");

    private static final String OUTRO_TAMANHO = "O pedido traz outro tamanho: ";

    /** Um item como o modelo o leu numa rodada, e os avisos que a conferência dá a ele hoje. */
    private record Lido(String rodada, String entrada, String nome, String trecho, boolean certo,
            List<String> avisos) {

        boolean comAvisoDoTamanho() {
            return avisos.stream().anyMatch(aviso -> aviso.startsWith(OUTRO_TAMANHO));
        }

        String descricao() {
            return rodada + " | " + entrada + " | " + nome + " | " + trecho;
        }
    }

    private static List<Lido> lidos;

    @BeforeAll
    static void conferirAsRodadas() throws IOException {
        JsonMapper json = JsonMapper.builder().build();
        lidos = new ArrayList<>();
        for (String rodada : RODADAS) {
            JsonNode resultado = json.readTree(EVAL.resolve("resultados").resolve(rodada).toFile());
            for (JsonNode entrada : resultado.path("entradas")) {
                String nomeDaEntrada = entrada.path("entrada").asString();
                String texto = Files.readString(EVAL.resolve("entradas").resolve(nomeDaEntrada + ".txt"),
                        StandardCharsets.UTF_8);
                ConferenciaDoTrecho conferencia = ConferenciaDoTrecho.doPedido(
                        RemocaoDeContato.remover(texto.trim()));
                List<String> esperados = new ArrayList<>();
                JsonNode gabarito = json.readTree(
                        EVAL.resolve("entradas").resolve(nomeDaEntrada + ".esperado.json").toFile());
                for (JsonNode esperado : gabarito.path("itens")) {
                    esperados.add(esperado.path("nome").asString());
                }
                for (JsonNode lido : entrada.path("modelo").path("itensLidos")) {
                    String nome = lido.path("nome").asString();
                    String trecho = lido.path("trecho").asString();
                    boolean certo = esperados.remove(nome);
                    lidos.add(new Lido(rodada.replace(".json", ""), nomeDaEntrada, nome, trecho, certo,
                            conferencia.avisos(trecho, nome)));
                }
            }
        }
    }

    @Test
    @DisplayName("as três rodadas têm os 178 itens certos e os 102 errados em que a regra foi medida")
    void asRodadas() {
        assertThat(lidos.stream().filter(Lido::certo)).hasSize(178);
        assertThat(lidos.stream().filter(lido -> !lido.certo())).hasSize(102);
    }

    @Test
    @DisplayName("nenhum item certo leva o aviso do tamanho")
    void nenhumCerto() {
        assertThat(lidos.stream().filter(Lido::certo).filter(Lido::comAvisoDoTamanho).map(Lido::descricao))
                .isEmpty();
    }

    @Test
    @DisplayName("os 25 itens errados de tamanho trocado levam o aviso do tamanho")
    void osErradosDeTamanhoTrocado() {
        String primeira = "2026-12-04-ollama_ministral-3_3b | ";
        String segunda = "2026-12-04-ollama_ministral-3_3b-catalogo-300 | ";
        String terceira = "2026-12-04-ollama_ministral-3_3b-catalogo-300-2 | ";
        String longo = "mercearia-grande-09-pedido-longo | ";
        assertThat(lidos.stream().filter(lido -> !lido.certo()).filter(Lido::comAvisoDoTamanho)
                .map(Lido::descricao)).containsExactlyInAnyOrder(
                // O tamanho no trecho, diferente do nome.
                primeira + "mercearia-05-abreviado | Café em pó 250 g | 1 pct café 500g",
                primeira + "mercearia-grande-07-par-encomenda | Refrigerante cola 1 litro | refrigerante cola 2 litros",
                segunda + "mercearia-06-acougue | Extrato de tomate 140 g | 800 g de tomate",
                terceira + "mercearia-06-acougue | Extrato de tomate 140 g | 800 g de tomate",
                terceira + longo + "Açúcar refinado 1 kg | açúcar cristal 5 kg",
                terceira + longo + "Molho de tomate com manjericão 300 g | molho de tomate 340 g",
                terceira + longo + "Ketchup 200 g | ketchup 400 g",
                terceira + longo + "Refrigerante laranja 1 litro | refrigerante laranja 2 litros",
                terceira + "mercearia-grande-10-pedido-longo-como-cliente-escreve | Açúcar refinado 1 kg"
                        + " | 1 açucar refinado 5kg",
                terceira + "mercearia-grande-10-pedido-longo-como-cliente-escreve | Água sanitária 1 litro"
                        + " | 1 agua sanitaria 2l",
                // O trecho sem tamanho, comparado pelo pedaço do pedido de onde veio.
                primeira + "mercearia-04-nao-achado | Ração para gatos 1 kg | 1 ração para gatos",
                segunda + "mercearia-04-nao-achado | Ração para gatos 1 kg | 1 ração de gato",
                terceira + "mercearia-04-nao-achado | Ração para gatos 1 kg | 1 ração de gato",
                segunda + "mercearia-grande-02-controle-acougue | Arroz tipo 1 1 kg | arroz tipo 1",
                terceira + "mercearia-grande-02-controle-acougue | Arroz tipo 1 1 kg | arroz tipo 1",
                segunda + "mercearia-grande-05-erro-no-comeco-hortifruti | Pizza congelada de muçarela 460 g"
                        + " | mussarela",
                terceira + "mercearia-grande-05-erro-no-comeco-hortifruti | Pizza congelada de muçarela 460 g"
                        + " | mussarela",
                segunda + longo + "Molho de tomate com manjericão 300 g | molho de tomate com manjericão",
                segunda + longo + "Sal refinado iodado 500 g | sal refinado iodado",
                // No empate do sal com a manteiga, vale o primeiro pedaço do pedido, o do sal.
                segunda + longo + "Manteiga sem sal 200 g | manteiga sem sal",
                segunda + longo + "Doce de leite pastoso 400 g | requeijão",
                segunda + longo + "Sardinha com molho de tomate 125 g | sardinha com molho de tomate",
                segunda + longo + "Ketchup 200 g | ketchup",
                segunda + longo + "Refrigerante laranja 1 litro | refrigerante laranja zero",
                segunda + longo + "Cerveja sem álcool lata 350 ml | cerveja sem álcool lata");
    }

    @Test
    @DisplayName("o aviso cita o tamanho que o pedido traz, também quando ele só está no pedaço")
    void aCitacao() {
        assertThat(lidos.stream().filter(lido -> lido.nome().equals("Ketchup 200 g") && !lido.certo())
                .map(Lido::avisos))
                .hasSize(2)
                .allSatisfy(avisos -> assertThat(avisos).contains("O pedido traz outro tamanho: 400 g."));
        assertThat(lidos.stream().filter(lido -> lido.trecho().equals("1 ração de gato")).map(Lido::avisos))
                .hasSize(2)
                .allSatisfy(avisos -> assertThat(avisos).contains("O pedido traz outro tamanho: 10kg."));
    }
}
