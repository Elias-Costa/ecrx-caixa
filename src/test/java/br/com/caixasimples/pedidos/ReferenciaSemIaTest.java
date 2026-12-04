package br.com.caixasimples.pedidos;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.ItemDoPedido;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.NaoAchado;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.RascunhoDoPedido;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Prende a régua sem IA do eval do pedido. Ela só vale como comparação se não mudar entre as rodadas,
 * então cada parte da regra tem um exemplo aqui, com um catálogo e pedidos inventados, fora das
 * mensagens do eval, para o teste não ensinar a régua a acertar o gabarito.
 */
class ReferenciaSemIaTest {

    /** Fora de ordem alfabética de propósito, como o catálogo cortado chega. */
    private static final List<ItemDoCatalogo> ENVIADOS = List.of(
            new ItemDoCatalogo("Torta de limão", "un"),
            new ItemDoCatalogo("Bolo de chocolate", "un"),
            new ItemDoCatalogo("Bolo de cenoura", "un"),
            new ItemDoCatalogo("Suco de laranja 1 litro", "un"),
            new ItemDoCatalogo("Suco de uva 1 litro", "un"),
            new ItemDoCatalogo("Pão de queijo", "un"),
            new ItemDoCatalogo("Café coado", "un"),
            new ItemDoCatalogo("X-Frango", "un"),
            new ItemDoCatalogo("Leite integral 1 litro", "un"),
            new ItemDoCatalogo("Queijo prato", "kg"));

    @Test
    @DisplayName("fica o item cujo nome contém mais palavras do trecho")
    void ficaOItemComMaisPalavras() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("2 bolo de chocolate", ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("Bolo de chocolate x 2");
    }

    @Test
    @DisplayName("no empate fica o primeiro em ordem alfabética, e a posição é a do catálogo enviado")
    void empateEmOrdemAlfabetica() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("1 bolo", ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("Bolo de cenoura x 1");
        assertThat(rascunho.itens().getFirst().posicao()).isEqualTo(3);
    }

    @Test
    @DisplayName("parte na quebra de linha, na vírgula, no ponto, no ponto e vírgula e no e sozinho")
    void partirEmTrechos() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("""
                2 suco de laranja, 1 pão de queijo e 3 café coado
                1 bolo de cenoura; 2 torta de limão. 4 suco de uva E 5 x-frango""", ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("Suco de laranja 1 litro x 2", "Pão de queijo x 1",
                "Café coado x 3", "Bolo de cenoura x 1", "Torta de limão x 2", "Suco de uva 1 litro x 4",
                "X-Frango x 5");
        assertThat(rascunho.itens()).extracting(ItemDoPedido::trecho)
                .startsWith("2 suco de laranja", "1 pão de queijo", "3 café coado");
    }

    @Test
    @DisplayName("a vírgula entre dois dígitos não parte o trecho, e 1,5 não é número sozinho")
    void virgulaDeNumero() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("1,5 queijo prato", ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("Queijo prato x 1");
        assertThat(rascunho.naoAchados()).isEmpty();
    }

    @Test
    @DisplayName("a quantidade é o número sozinho mais perto antes da primeira palavra casada")
    void numeroMaisPertoAntes() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("""
                3 x-frango
                [10:15] Bia: 4 torta de limão
                3 cx leite integral 1 litro
                2x café coado""", ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("X-Frango x 3", "Torta de limão x 4",
                "Leite integral 1 litro x 3", "Café coado x 1");
    }

    @Test
    @DisplayName("sem número vale 1, e grama e número por extenso não se convertem")
    void semNumeroValeUm() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("duas tortas de limão\n300g queijo prato",
                ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("Torta de limão x 1", "Queijo prato x 1");
    }

    @Test
    @DisplayName("acento e maiúscula não contam")
    void acentoEMaiusculaNaoContam() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("1 PAO DE QUEIJO\n2 cafe coado", ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("Pão de queijo x 1", "Café coado x 2");
    }

    @Test
    @DisplayName("o trecho sem palavra no nome de item algum vira não achado inteiro")
    void trechoSemItemViraNaoAchado() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("boa tarde\n2 pastel de vento\n1 café coado",
                ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("Café coado x 1");
        assertThat(rascunho.naoAchados()).extracting(NaoAchado::trecho)
                .containsExactly("boa tarde", "2 pastel de vento");
    }

    @Test
    @DisplayName("o mesmo item em dois trechos sai duas vezes")
    void mesmoItemDuasVezes() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("1 café coado\n2 café coado", ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("Café coado x 1", "Café coado x 2");
    }

    @Test
    @DisplayName("a palavra curta não casa, e o e no meio da palavra não parte o trecho")
    void palavraCurtaNaoCasa() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("1 de\n2 leite e 1 x", ENVIADOS);

        assertThat(lidos(rascunho)).containsExactly("Leite integral 1 litro x 2");
        assertThat(rascunho.naoAchados()).extracting(NaoAchado::trecho).containsExactly("1 de", "1 x");
    }

    @Test
    @DisplayName("a quantidade é inteira, sem casa decimal")
    void quantidadeInteira() {
        RascunhoDoPedido rascunho = ReferenciaSemIa.ler("12 pão de queijo", ENVIADOS);

        assertThat(rascunho.itens().getFirst().quantidade()).isEqualByComparingTo(new BigDecimal("12"));
    }

    private static List<String> lidos(RascunhoDoPedido rascunho) {
        return rascunho.itens().stream()
                .map(item -> ENVIADOS.get(item.posicao() - 1).nome() + " x "
                        + item.quantidade().stripTrailingZeros().toPlainString())
                .toList();
    }
}
