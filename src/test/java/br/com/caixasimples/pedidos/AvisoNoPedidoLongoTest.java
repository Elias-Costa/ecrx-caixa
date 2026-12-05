package br.com.caixasimples.pedidos;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import br.com.caixasimples.pedidos.application.RemocaoDeContato;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.ItemDoPedido;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.RascunhoDoPedido;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * O aviso do trecho sobre a leitura que o motivou: o pedido longo do eval, de 31 itens escritos como no
 * catálogo, lido pelo modelo local com 300 itens do catálogo grande em 2026-12-04. O modelo inventou 17
 * itens e escreveu o trecho de vários deles pelo nome do item errado, e a conferência os mostraria como
 * confirmados pelo pedido.
 *
 * <p>O rascunho fica aqui, copiado do resultado daquela rodada, e não lido do arquivo de resultado, que
 * outra rodada do mesmo dia pode substituir. O texto do pedido é o da entrada do eval. O catálogo é só o dos
 * itens lidos, porque a conferência olha o nome do item apontado, e não a lista inteira.
 */
class AvisoNoPedidoLongoTest {

    private static final Path PEDIDO = Path.of("eval", "pedido", "entradas",
            "mercearia-grande-09-pedido-longo.txt");

    /** Um item como o modelo o leu: o nome do item que ele apontou, a quantidade e o trecho que escreveu. */
    private record Lido(String nome, String quantidade, String trecho) {
    }

    private static final List<Lido> LIDOS = List.of(
            new Lido("Molho tártaro 150 ml", null, "açúcar cristal"),
            new Lido("Feijão carioca 1 kg", "1", "feijão carioca"),
            new Lido("Carne moída de segunda", "1", "café em pó extraforte"),
            new Lido("Leite integral 1 litro", "1", "leite integral"),
            new Lido("Macarrão espaguete com ovos 500 g", "1", "macarrão espaguete com ovos"),
            new Lido("Molho de tomate com manjericão 300 g", "1", "molho de tomate com manjericão"),
            new Lido("Farinha de mandioca 1 kg", "1", "farinha de mandioca crua"),
            new Lido("Sal refinado iodado 500 g", "1", "sal refinado iodado"),
            new Lido("Óleo de soja 900 ml", "1", "óleo de soja"),
            new Lido("Biscoito cream cracker integral 200 g", "1", "biscoito cream cracker integral"),
            new Lido("Manteiga sem sal 200 g", "1", "manteiga sem sal"),
            new Lido("Doce de leite pastoso 400 g", "1", "requeijão"),
            new Lido("Sardinha com molho de tomate 125 g", "1", "sardinha com molho de tomate"),
            new Lido("Extrato de tomate 140 g", "1", "extrato de tomate"),
            new Lido("Ketchup 200 g", "1", "ketchup"),
            new Lido("Maionese 500 g", "1", "maionese"),
            new Lido("Tempero pronto completo", "1", "tempero pronto completo"),
            new Lido("Vinagre de álcool 750 ml", "1", "vinagre de álcool"),
            new Lido("Batata chips sabor cebola e salsa 100 g", null, "batata chips sabor cebola e salsa"),
            new Lido("Guaraná 2 litros", "2", "guaraná"),
            new Lido("Refrigerante laranja 1 litro", "2", "refrigerante laranja zero"),
            new Lido("Cerveja sem álcool lata 350 ml", "12", "cerveja sem álcool lata"),
            new Lido("Papel higiênico 12 rolos", "1", "papel higiênico 12 rolos"),
            new Lido("Água sanitária 1 litro", "2", "água sanitária"),
            new Lido("Limpador multiuso de limão 500 ml", "1", "limpador multiuso de limão"),
            new Lido("Palha de aço", "1", "palha de aço"),
            new Lido("Batata chips palha 100 g", "1", "saco de lixo 50 litros preto"),
            new Lido("Leite integral caixa 1 litro", "6", "sabonete 90 g"),
            new Lido("Creme dental com carvão 90 g", "2", "creme dental com carvão"));

    private static Map<String, ItemDoPedido> porNome;

    @BeforeAll
    static void lerOPedidoLongo() throws IOException {
        String texto = Files.readString(PEDIDO, StandardCharsets.UTF_8);
        List<ItemDoCatalogo> catalogo = new ArrayList<>();
        StringJoiner itens = new StringJoiner(", ", "{\"itens\": [", "], \"naoAchados\": []}");
        for (Lido lido : LIDOS) {
            catalogo.add(new ItemDoCatalogo(lido.nome(), null));
            itens.add("{\"item\": " + catalogo.size() + ", \"quantidade\": " + lido.quantidade()
                    + ", \"trecho\": \"" + lido.trecho() + "\"}");
        }

        RascunhoDoPedido rascunho = ValidacaoDoRascunhoDoPedido.validar(itens.toString(), catalogo,
                RemocaoDeContato.remover(texto.trim()));

        porNome = new LinkedHashMap<>();
        for (ItemDoPedido item : rascunho.itens()) {
            porNome.put(catalogo.get(item.posicao() - 1).nome(), item);
        }
        assertThat(porNome).hasSize(LIDOS.size());
    }

    private static List<String> comAviso() {
        return porNome.entrySet().stream().filter(item -> !item.getValue().avisos().isEmpty())
                .map(Map.Entry::getKey).toList();
    }

    @Test
    @DisplayName("os itens de trecho inventado ou trocado levam aviso, e o certo com uma palavra inventada também")
    void trechoInventado() {
        assertThat(comAviso()).containsExactlyInAnyOrder(
                // A palavra que o pedido não tem: o trecho foi escrito pelo nome do item.
                "Carne moída de segunda", "Macarrão espaguete com ovos 500 g",
                "Molho de tomate com manjericão 300 g", "Sal refinado iodado 500 g", "Manteiga sem sal 200 g",
                "Sardinha com molho de tomate 125 g", "Batata chips sabor cebola e salsa 100 g",
                "Refrigerante laranja 1 litro", "Cerveja sem álcool lata 350 ml",
                "Limpador multiuso de limão 500 ml", "Creme dental com carvão 90 g",
                // O trecho do pedido sem nada do nome: o número da lista foi trocado.
                "Molho tártaro 150 ml", "Doce de leite pastoso 400 g", "Batata chips palha 100 g",
                "Leite integral caixa 1 litro",
                // O trecho copiado sem o tamanho, e o pedaço do pedido de onde veio pede outro.
                "Ketchup 200 g",
                // Certo, mas com crua no trecho: o aviso custa um toque.
                "Farinha de mandioca 1 kg");
    }

    @Test
    @DisplayName("o item certo com o trecho copiado do pedido não leva aviso")
    void trechoCopiado() {
        for (String certo : List.of("Feijão carioca 1 kg", "Leite integral 1 litro", "Óleo de soja 900 ml",
                "Extrato de tomate 140 g", "Maionese 500 g", "Tempero pronto completo",
                "Vinagre de álcool 750 ml", "Guaraná 2 litros", "Papel higiênico 12 rolos",
                "Água sanitária 1 litro", "Palha de aço")) {
            assertThat(porNome.get(certo).avisos()).as(certo).isEmpty();
        }
    }

    @Test
    @DisplayName("o aviso diz qual regra falhou, sem mexer na quantidade")
    void qualRegra() {
        assertThat(porNome.get("Macarrão espaguete com ovos 500 g").avisos())
                .containsExactly("O trecho não está assim no pedido.");
        assertThat(porNome.get("Molho tártaro 150 ml").avisos())
                .containsExactly("O trecho não se parece com o nome do item.");
        assertThat(porNome.get("Batata chips palha 100 g").avisos()).containsExactly(
                "O trecho não está assim no pedido.", "O trecho não se parece com o nome do item.");
        assertThat(porNome.get("Cerveja sem álcool lata 350 ml").quantidade()).isEqualByComparingTo("12");
        assertThat(porNome.get("Ketchup 200 g").avisos()).containsExactly("O pedido traz outro tamanho: 400 g.");
        assertThat(porNome.get("Cerveja sem álcool lata 350 ml").avisos()).containsExactly(
                "O trecho não está assim no pedido.", "O pedido traz outro tamanho: 473 ml.");
    }

    /**
     * O limite das regras, para ninguém contar com o aviso onde ele não vem: o trecho inventado com palavras
     * que o pedido tem noutra linha, vindo de um pedaço sem tamanho.
     */
    @Test
    @DisplayName("a regra não pega a palavra inventada que o pedido tem noutra linha")
    void limiteConhecido() {
        assertThat(porNome.get("Biscoito cream cracker integral 200 g").avisos()).isEmpty();
    }
}
