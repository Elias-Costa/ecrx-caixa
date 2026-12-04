package br.com.caixasimples.pedidos;

import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * O corte do catálogo como o aplicativo o faz no aparelho, em
 * {@code frontend/src/telas/catalogoDoPedido.ts}, repetido aqui para o eval mandar ao modelo a mesma lista
 * que o aparelho mandaria. É cópia, e não chamada, porque o corte roda no aparelho. Os casos de
 * {@code catalogoDoPedido.casos.json}, ao lado do corte, são lidos pelo teste do aplicativo e pelo
 * {@link SelecaoDoCatalogoTest}: mudar um lado sem o outro quebra um dos dois testes.
 *
 * <p>A regra, inteira:
 *
 * <ol>
 *   <li>a ordem alfabética é a do nome sem acento e em minúsculas, comparado caractere a caractere, com o
 *       nome no empate; até o máximo, vão todos nessa ordem;
 *   <li>acima dele, as palavras do pedido são as de três caracteres ou mais, sem acento e em minúsculas,
 *       sem repetir, na ordem em que aparecem;
 *   <li>o grau de um item para uma palavra é o mais forte entre as palavras do nome: a mesma palavra, ou
 *       uma começando pela outra quando a mais curta tem quatro letras ou mais; o mesmo começo de três
 *       letras; o mesmo começo de três letras pela grafia simplificada;
 *   <li>a lista de cada palavra tem os itens com grau, do mais forte ao mais fraco; no mesmo grau, antes o
 *       parecido com mais palavras do pedido, depois a ordem alfabética;
 *   <li>na rodada n, cada palavra oferece o n-ésimo item da sua lista, que entra se ainda não entrou; se
 *       já entrou, a palavra perde a vez; acabadas as listas, o resto completa em ordem alfabética.
 * </ol>
 */
final class SelecaoDoCatalogo {

    private static final Locale PORTUGUES = Locale.forLanguageTag("pt-BR");

    private static final int LETRAS_DO_COMECO = 3;
    private static final int LETRAS_DO_PREFIXO = 4;

    private static final int MESMA_PALAVRA = 3;
    private static final int MESMO_COMECO = 2;
    private static final int MESMA_GRAFIA = 1;
    private static final int NENHUM = 0;

    private record Troca(Pattern de, String para) {
    }

    /** As mesmas trocas do aplicativo, na mesma ordem, cada uma sobre o resultado da anterior. */
    private static final List<Troca> TROCAS_DA_GRAFIA = List.of(
            new Troca(Pattern.compile("[cs]h"), "x"),
            new Troca(Pattern.compile("ph"), "f"),
            new Troca(Pattern.compile("lh"), "li"),
            new Troca(Pattern.compile("nh"), "ni"),
            new Troca(Pattern.compile("qu"), "k"),
            new Troca(Pattern.compile("q"), "k"),
            new Troca(Pattern.compile("gu(?=[ei])"), "g"),
            new Troca(Pattern.compile("g(?=[ei])"), "j"),
            new Troca(Pattern.compile("[sx]c(?=[ei])"), "s"),
            new Troca(Pattern.compile("c(?=[ei])"), "s"),
            new Troca(Pattern.compile("c"), "k"),
            new Troca(Pattern.compile("ss"), "s"),
            new Troca(Pattern.compile("z"), "s"),
            new Troca(Pattern.compile("y"), "i"),
            new Troca(Pattern.compile("w"), "v"),
            new Troca(Pattern.compile("h"), ""));

    /**
     * O que o trim do navegador tira das pontas: além do espaço comum, o espaço sem quebra, os separadores
     * de linha e de parágrafo e a marca de ordem de bytes. O trim do Java só tira até o espaço comum.
     */
    private static final Pattern PONTAS = Pattern.compile("^[\\s\\p{Z}\\x{FEFF}]+|[\\s\\p{Z}\\x{FEFF}]+$");
    private static final Pattern MARCAS = Pattern.compile("\\p{M}+");
    private static final Pattern FORA_DA_PALAVRA = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern LETRA_REPETIDA = Pattern.compile("(\\p{L})\\1+");

    private record Palavra(String busca, String grafia) {
    }

    private record ItemComChave(ItemDoCatalogo item, String chave) {
    }

    private SelecaoDoCatalogo() {
    }

    /**
     * Os itens que o aplicativo mandaria com o pedido, na ordem em que mandaria.
     *
     * @param maximo o máximo de itens enviados; o aplicativo e o servidor usam 300
     */
    static List<ItemDoCatalogo> comoOAplicativo(List<ItemDoCatalogo> catalogo, String pedido, int maximo) {
        List<ItemDoCatalogo> ordenados = emOrdemAlfabetica(catalogo);
        if (ordenados.size() <= maximo) {
            return ordenados;
        }

        List<Palavra> doPedido = semRepetir(palavras(pedido));
        int[][] graus = new int[ordenados.size()][];
        int[] parecidas = new int[ordenados.size()];
        for (int indice = 0; indice < ordenados.size(); indice++) {
            graus[indice] = grausDoItem(palavras(ordenados.get(indice).nome()), doPedido);
            for (int grauDaPalavra : graus[indice]) {
                if (grauDaPalavra > NENHUM) {
                    parecidas[indice]++;
                }
            }
        }
        List<List<Integer>> listas = new ArrayList<>();
        for (int coluna = 0; coluna < doPedido.size(); coluna++) {
            int daPalavra = coluna;
            List<Integer> lista = new ArrayList<>();
            for (int indice = 0; indice < ordenados.size(); indice++) {
                if (graus[indice][daPalavra] > NENHUM) {
                    lista.add(indice);
                }
            }
            lista.sort(Comparator.<Integer>comparingInt(indice -> -graus[indice][daPalavra])
                    .thenComparingInt(indice -> -parecidas[indice])
                    .thenComparingInt(indice -> indice));
            listas.add(lista);
        }

        List<Integer> escolhidos = new ArrayList<>();
        Set<Integer> entrou = new HashSet<>();
        int rodadas = listas.stream().mapToInt(List::size).max().orElse(0);
        for (int rodada = 0; rodada < rodadas && escolhidos.size() < maximo; rodada++) {
            for (List<Integer> lista : listas) {
                if (rodada >= lista.size() || escolhidos.size() >= maximo) {
                    continue;
                }
                int indice = lista.get(rodada);
                if (entrou.add(indice)) {
                    escolhidos.add(indice);
                }
            }
        }
        for (int indice = 0; indice < ordenados.size() && escolhidos.size() < maximo; indice++) {
            if (entrou.add(indice)) {
                escolhidos.add(indice);
            }
        }
        return escolhidos.stream().map(ordenados::get).toList();
    }

    /** A palavra pela grafia simplificada; o ç vira s antes de sair o acento, que faria dele um c. */
    static String grafiaSimplificada(String palavra) {
        String grafia = paraBusca(Normalizer.normalize(palavra, Normalizer.Form.NFC).toLowerCase(PORTUGUES)
                .replace("ç", "s"));
        for (Troca troca : TROCAS_DA_GRAFIA) {
            grafia = troca.de().matcher(grafia).replaceAll(troca.para());
        }
        return LETRA_REPETIDA.matcher(grafia).replaceAll("$1");
    }

    /** Como o paraBusca do aplicativo: aparado, sem acento e em minúsculas. */
    private static String paraBusca(String texto) {
        String aparado = PONTAS.matcher(texto).replaceAll("");
        return MARCAS.matcher(Normalizer.normalize(aparado, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(PORTUGUES);
    }

    private static List<Palavra> palavras(String texto) {
        List<Palavra> palavras = new ArrayList<>();
        for (String palavra : FORA_DA_PALAVRA.split(Normalizer.normalize(texto, Normalizer.Form.NFC))) {
            String busca = paraBusca(palavra);
            if (busca.length() >= LETRAS_DO_COMECO) {
                palavras.add(new Palavra(busca, grafiaSimplificada(palavra)));
            }
        }
        return palavras;
    }

    private static List<Palavra> semRepetir(List<Palavra> doPedido) {
        Set<String> vistas = new HashSet<>();
        return doPedido.stream().filter(palavra -> vistas.add(palavra.busca())).toList();
    }

    private static String comecoDe(String texto) {
        return texto.substring(0, LETRAS_DO_COMECO);
    }

    private static int grau(Palavra doPedido, Palavra doNome) {
        boolean pedidoMaisCurto = doPedido.busca().length() <= doNome.busca().length();
        String curta = pedidoMaisCurto ? doPedido.busca() : doNome.busca();
        String longa = pedidoMaisCurto ? doNome.busca() : doPedido.busca();
        if (curta.equals(longa) || (curta.length() >= LETRAS_DO_PREFIXO && longa.startsWith(curta))) {
            return MESMA_PALAVRA;
        }
        if (comecoDe(doPedido.busca()).equals(comecoDe(doNome.busca()))) {
            return MESMO_COMECO;
        }
        boolean grafiasComComeco = doPedido.grafia().length() >= LETRAS_DO_COMECO
                && doNome.grafia().length() >= LETRAS_DO_COMECO;
        if (grafiasComComeco && comecoDe(doPedido.grafia()).equals(comecoDe(doNome.grafia()))) {
            return MESMA_GRAFIA;
        }
        return NENHUM;
    }

    private static int[] grausDoItem(List<Palavra> doNome, List<Palavra> doPedido) {
        int[] graus = new int[doPedido.size()];
        for (int coluna = 0; coluna < doPedido.size(); coluna++) {
            for (Palavra doItem : doNome) {
                graus[coluna] = Math.max(graus[coluna], grau(doPedido.get(coluna), doItem));
            }
        }
        return graus;
    }

    /** A mesma ordem do aplicativo: a comparação de {@link String} é por caractere, como a do navegador. */
    private static List<ItemDoCatalogo> emOrdemAlfabetica(List<ItemDoCatalogo> catalogo) {
        return catalogo.stream()
                .map(item -> new ItemComChave(item, paraBusca(item.nome())))
                .sorted(Comparator.comparing(ItemComChave::chave)
                        .thenComparing(comChave -> comChave.item().nome()))
                .map(ItemComChave::item)
                .toList();
    }
}
