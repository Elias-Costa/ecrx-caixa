package br.com.caixasimples.pedidos;

import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.ItemDoPedido;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.NaoAchado;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.RascunhoDoPedido;
import java.math.BigDecimal;
import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A régua sem IA do eval do pedido: lê a mesma mensagem, com o mesmo catálogo enviado, só casando
 * palavras, para o eval dizer em que pedido o modelo paga o custo e a espera. Não é recurso do
 * aplicativo e não se ajusta ao gabarito: a regra foi escrita antes da primeira rodada, e mudá-la muda a
 * régua, o que tira a comparação com as rodadas anteriores. Por isso ela está presa por um teste da
 * suíte padrão.
 *
 * <p>A regra, inteira:
 *
 * <ol>
 *   <li>o pedido se parte em trechos na quebra de linha, no ponto e na vírgula que não estão entre dois
 *       dígitos, no ponto e vírgula e na palavra e sozinha;
 *   <li>as palavras do trecho são as de três caracteres ou mais, sem acento e em minúsculas;
 *   <li>em cada trecho fica o item cujo nome, sem acento e em minúsculas, contém mais palavras do trecho
 *       como pedaço, como a busca do balcão compara; no empate, o primeiro em ordem alfabética do nome,
 *       como a lista do balcão mostra; sem nenhuma, o trecho vira não achado;
 *   <li>a quantidade é o número inteiro escrito sozinho entre espaços mais perto antes da primeira
 *       palavra casada, ou 1. Grama, dúzia, fração e número por extenso não se convertem.
 * </ol>
 *
 * <p>A conta das palavras é uma cópia da que o corte do catálogo usa, e não uma chamada a ela: se o
 * corte mudar, a régua fica onde estava.
 */
final class ReferenciaSemIa {

    private static final Locale PORTUGUES = Locale.forLanguageTag("pt-BR");

    /** As palavras mais curtas que isso, como de, um e o x de x-bacon, casariam com quase tudo. */
    private static final int LETRAS_DA_PALAVRA = 3;

    /**
     * A quebra de linha, o ponto e vírgula, o ponto e a vírgula fora de um número e a palavra e entre
     * espaços. O ponto e a vírgula entre dois dígitos ficam, para 1,5 continuar um número só.
     */
    private static final Pattern FIM_DE_TRECHO =
            Pattern.compile("\\R|;|(?<!\\d)[.,]|[.,](?!\\d)|(?<!\\S)[eE](?!\\S)");

    private static final Pattern ESPACOS = Pattern.compile("\\s+");
    private static final Pattern SO_DIGITOS = Pattern.compile("\\d+");

    private ReferenciaSemIa() {
    }

    /**
     * O rascunho que a régua tira do pedido.
     *
     * @param pedido   o texto que vai ao modelo, já sem o contato
     * @param enviados o catálogo na ordem em que foi enviado; a posição do item lido é a dele ali
     */
    static RascunhoDoPedido ler(String pedido, List<ItemDoCatalogo> enviados) {
        Collator alfabetica = Collator.getInstance(PORTUGUES);
        List<ItemDoPedido> itens = new ArrayList<>();
        List<NaoAchado> naoAchados = new ArrayList<>();
        for (String aparado : trechos(pedido)) {
            Set<String> palavras = palavras(aparado);
            int escolhido = -1;
            int maisPalavras = 0;
            for (int indice = 0; indice < enviados.size(); indice++) {
                int casadas = casadas(palavras, enviados.get(indice).nome());
                boolean ganha = casadas > maisPalavras
                        || (casadas == maisPalavras && casadas > 0
                        && alfabetica.compare(enviados.get(indice).nome(),
                                enviados.get(escolhido).nome()) < 0);
                if (ganha) {
                    escolhido = indice;
                    maisPalavras = casadas;
                }
            }
            if (escolhido < 0) {
                naoAchados.add(new NaoAchado(aparado));
                continue;
            }
            BigDecimal quantidade = quantidade(aparado, paraComparar(enviados.get(escolhido).nome()));
            itens.add(new ItemDoPedido(escolhido + 1, quantidade, aparado, List.of(), List.of()));
        }
        return new RascunhoDoPedido(itens, naoAchados, false);
    }

    /**
     * O pedido partido em trechos, cada um aparado, sem os em branco. O servidor parte o pedido do mesmo
     * jeito para achar o pedaço de onde veio o trecho de um item lido, numa cópia própria; um teste exige
     * que as duas deem os mesmos pedaços.
     */
    static List<String> trechos(String pedido) {
        List<String> trechos = new ArrayList<>();
        for (String trecho : FIM_DE_TRECHO.split(pedido)) {
            String aparado = trecho.trim();
            if (!aparado.isEmpty()) {
                trechos.add(aparado);
            }
        }
        return trechos;
    }

    /** As palavras de três caracteres ou mais, sem acento e em minúsculas, sem repetir. */
    static Set<String> palavras(String texto) {
        Set<String> palavras = new LinkedHashSet<>();
        for (String palavra : paraComparar(texto).split("[^\\p{L}\\p{N}]+")) {
            if (palavra.length() >= LETRAS_DA_PALAVRA) {
                palavras.add(palavra);
            }
        }
        return palavras;
    }

    private static int casadas(Set<String> palavras, String nome) {
        String comparado = paraComparar(nome);
        int casadas = 0;
        for (String palavra : palavras) {
            if (comparado.contains(palavra)) {
                casadas++;
            }
        }
        return casadas;
    }

    /**
     * O número sozinho mais perto antes do pedaço do trecho onde está a primeira palavra que o nome
     * contém. Procurar só o vizinho imediato perderia o 2 de 2 x-bacon, em que o pedaço casado é
     * x-bacon inteiro, e o 3 de 3 cx leite, em que a embalagem fica no meio.
     */
    private static BigDecimal quantidade(String trecho, String nomeComparado) {
        List<String> pedacos = Arrays.stream(ESPACOS.split(trecho.trim())).toList();
        int primeiroCasado = -1;
        for (int indice = 0; indice < pedacos.size() && primeiroCasado < 0; indice++) {
            for (String palavra : palavras(pedacos.get(indice))) {
                if (nomeComparado.contains(palavra)) {
                    primeiroCasado = indice;
                    break;
                }
            }
        }
        for (int indice = primeiroCasado - 1; indice >= 0; indice--) {
            if (SO_DIGITOS.matcher(pedacos.get(indice)).matches()) {
                return new BigDecimal(pedacos.get(indice));
            }
        }
        return BigDecimal.ONE;
    }

    /** Sem acento e em minúsculas, como a busca do balcão compara. */
    private static String paraComparar(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
                .toLowerCase(PORTUGUES).trim();
    }
}
