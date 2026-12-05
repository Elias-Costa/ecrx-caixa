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
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A divisão do pedido em pedaços tem duas cópias: a da régua sem IA do eval e a do servidor, que acha o
 * pedaço de onde veio o trecho de um item lido para conferir o tamanho. A régua não chama o servidor, para
 * não mudar quando o aviso mudar; por isso este teste exige que as duas partam igual os pedidos que a régua
 * lê e as bordas da regra.
 */
class PedacosDoPedidoTest {

    private static final Path ENTRADAS = Path.of("eval", "pedido", "entradas");

    /** Cada entrada do eval como vai ao modelo, já sem o contato, que é o texto que as duas partem. */
    static Stream<Arguments> entradas() throws IOException {
        List<Path> arquivos;
        try (Stream<Path> listados = Files.list(ENTRADAS)) {
            arquivos = listados.filter(arquivo -> arquivo.getFileName().toString().endsWith(".txt")).sorted()
                    .toList();
        }
        List<Arguments> entradas = new ArrayList<>();
        for (Path arquivo : arquivos) {
            String texto = Files.readString(arquivo, StandardCharsets.UTF_8);
            entradas.add(Arguments.of(arquivo.getFileName().toString(), RemocaoDeContato.remover(texto.trim())));
        }
        return entradas.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("entradas")
    @DisplayName("o servidor parte cada entrada do eval como a régua")
    void entradaDoEval(String arquivo, String pedido) {
        assertThat(ConferenciaDoTrecho.pedacosDoPedido(pedido)).isEqualTo(ReferenciaSemIa.trechos(pedido));
    }

    @Test
    @DisplayName("as entradas do eval existem")
    void asEntradasExistem() throws IOException {
        assertThat(entradas()).isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2 leite 1,5 l. 1 café E açúcar; 3 pão\r\n2 ovos",
            "1.5 l, 2,5 kg e 3 ovos.",
            "Boa tarde!\n\n  1 arroz 5 kg  \n\t\n2 feijão e\nleite",
            "ketchup 400 g.",
            "e",
            "   "})
    @DisplayName("as bordas da regra saem iguais nas duas cópias")
    void bordas(String pedido) {
        assertThat(ConferenciaDoTrecho.pedacosDoPedido(pedido)).isEqualTo(ReferenciaSemIa.trechos(pedido));
    }

    @Test
    @DisplayName("o decimal fica inteiro, e a quebra de linha, o ponto, a vírgula, o ponto e vírgula e o e partem")
    void comoParte() {
        assertThat(ConferenciaDoTrecho.pedacosDoPedido("2 leite 1,5 l. 1 café E açúcar; 3 pão\r\n2 ovos, 1 sal"))
                .containsExactly("2 leite 1,5 l", "1 café", "açúcar", "3 pão", "2 ovos", "1 sal");
    }
}
