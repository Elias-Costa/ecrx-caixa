package br.com.caixasimples.pedidos.application;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Confere, sem modelo, o trecho que o modelo escreveu para cada item lido. A conferência na tela mostra o
 * trecho ao lado do item para o operador ver de onde ele veio; o modelo, porém, às vezes escreve o trecho
 * pelo nome do item que escolheu, e não pelo pedido, e o item trocado passa a parecer confirmado. Só uma
 * regra fora do modelo pega esse trecho.
 *
 * <p>Duas regras, cada uma com o seu aviso, em texto de tela:
 *
 * <ol>
 *   <li>toda palavra do trecho, de três caracteres ou mais e que não seja só número, está entre as
 *       palavras do texto que foi ao modelo; a que não está foi escrita por ele;
 *   <li>alguma palavra do trecho é parecida com alguma do nome do item, pelo mesmo começo de três letras
 *       ou pelo mesmo começo na grafia simplificada; sem nenhuma, o item pode ser outro, e o trecho vazio
 *       não confirma nada.
 * </ol>
 *
 * <p>A palavra é como no corte do catálogo que o aplicativo faz: separada por tudo o que não é letra nem
 * dígito, sem acento e em minúsculas. O aviso não é pendência: não esvazia a quantidade nem impede
 * incluir o item; a tela o traz desmarcado, e o operador o marca se estiver certo. A abreviação colada,
 * como xbacon para X-Bacon, sai com aviso, porque nenhuma palavra começa igual.
 *
 * <p><strong>A grafia simplificada é cópia da do aplicativo</strong>, que a usa para escolher os itens do
 * catálogo que vão com o pedido. O arquivo de casos ao lado do corte, no aplicativo, é lido pelo teste de
 * cada lado: mudar uma cópia sem a outra quebra um dos dois.
 */
public final class ConferenciaDoTrecho {

    static final String FORA_DO_PEDIDO = "O trecho não está assim no pedido.";
    static final String DIFERENTE_DO_ITEM = "O trecho não se parece com o nome do item.";

    private static final Locale PORTUGUES = Locale.forLanguageTag("pt-BR");

    /** As letras do começo que comparam duas palavras, as mesmas do corte do catálogo. */
    private static final int LETRAS_DO_COMECO = 3;

    private record Troca(Pattern de, String para) {
    }

    /**
     * As trocas da grafia simplificada, nesta ordem, cada uma sobre o resultado da anterior. Juntam o que
     * soa igual e se escreve diferente no começo da palavra: sebola e cebola, xuxu e chuchu, kiabo e
     * quiabo, giló e jiló, mussarela e muçarela.
     */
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
     * de linha e de parágrafo e a marca de ordem de bytes. O trim do Java só tira até o espaço comum, e a
     * grafia daria outra resposta que a do aplicativo para a mesma entrada.
     */
    private static final Pattern PONTAS = Pattern.compile("^[\\s\\p{Z}\\x{FEFF}]+|[\\s\\p{Z}\\x{FEFF}]+$");
    private static final Pattern MARCAS = Pattern.compile("\\p{M}+");
    private static final Pattern FORA_DA_PALAVRA = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern LETRA_REPETIDA = Pattern.compile("(\\p{L})\\1+");
    private static final Pattern SO_NUMERO = Pattern.compile("\\p{N}+");

    private record Palavra(String busca, String grafia) {
    }

    /** As palavras do texto que foi ao modelo, sem acento e em minúsculas, de qualquer tamanho. */
    private final Set<String> palavrasDoPedido;

    private ConferenciaDoTrecho(Set<String> palavrasDoPedido) {
        this.palavrasDoPedido = palavrasDoPedido;
    }

    /**
     * @param pedido o texto que foi ao modelo, já sem o telefone e o e-mail: uma palavra que só existia
     *               no contato não chegou ao modelo, e o trecho que a traz não veio do pedido que ele leu
     */
    public static ConferenciaDoTrecho doPedido(String pedido) {
        Set<String> palavras = new HashSet<>();
        for (Palavra palavra : palavras(pedido == null ? "" : pedido)) {
            palavras.add(palavra.busca());
        }
        return new ConferenciaDoTrecho(palavras);
    }

    /**
     * @param trecho     o que o modelo escreveu como as palavras do pedido que deram o item
     * @param nomeDoItem o nome do item do catálogo que o modelo apontou
     * @return um aviso por regra que o trecho não passa, na ordem das regras; vazia quando passa nas duas
     */
    public List<String> avisos(String trecho, String nomeDoItem) {
        List<Palavra> doTrecho = palavrasQueContam(palavras(trecho == null ? "" : trecho));
        List<Palavra> doNome = palavrasQueContam(palavras(nomeDoItem == null ? "" : nomeDoItem));

        List<String> avisos = new ArrayList<>();
        boolean todasNoPedido = doTrecho.stream()
                .allMatch(palavra -> palavrasDoPedido.contains(palavra.busca()));
        if (!todasNoPedido) {
            avisos.add(FORA_DO_PEDIDO);
        }
        boolean algumaParecida = doTrecho.stream()
                .anyMatch(doPedido -> doNome.stream().anyMatch(doItem -> parecidas(doPedido, doItem)));
        if (!algumaParecida) {
            avisos.add(DIFERENTE_DO_ITEM);
        }
        return List.copyOf(avisos);
    }

    /**
     * A palavra pela grafia simplificada. O ç vira s antes de sair o acento, que faria dele um c, e o c
     * viraria k; a letra repetida em seguida vira uma no fim, e o dígito repetido fica.
     */
    public static String grafiaSimplificada(String palavra) {
        String grafia = paraBusca(Normalizer.normalize(palavra, Normalizer.Form.NFC).toLowerCase(PORTUGUES)
                .replace("ç", "s"));
        for (Troca troca : TROCAS_DA_GRAFIA) {
            grafia = troca.de().matcher(grafia).replaceAll(troca.para());
        }
        return LETRA_REPETIDA.matcher(grafia).replaceAll("$1");
    }

    /** Como a busca do aplicativo compara: aparado, sem acento e em minúsculas. */
    private static String paraBusca(String texto) {
        String aparado = PONTAS.matcher(texto).replaceAll("");
        return MARCAS.matcher(Normalizer.normalize(aparado, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(PORTUGUES);
    }

    private static List<Palavra> palavras(String texto) {
        List<Palavra> palavras = new ArrayList<>();
        for (String palavra : FORA_DA_PALAVRA.split(Normalizer.normalize(texto, Normalizer.Form.NFC))) {
            String busca = paraBusca(palavra);
            if (!busca.isEmpty()) {
                palavras.add(new Palavra(busca, grafiaSimplificada(palavra)));
            }
        }
        return palavras;
    }

    /**
     * As que contam nas duas regras: três caracteres ou mais, como no corte, e não só número. O número do
     * trecho é a quantidade ou o tamanho, que o operador confere no campo e no nome, e não diz qual é o item.
     */
    private static List<Palavra> palavrasQueContam(List<Palavra> palavras) {
        return palavras.stream()
                .filter(palavra -> palavra.busca().length() >= LETRAS_DO_COMECO)
                .filter(palavra -> !SO_NUMERO.matcher(palavra.busca()).matches())
                .toList();
    }

    /** O mesmo começo de três letras, ou o mesmo começo pela grafia, que só tem começo com três letras. */
    private static boolean parecidas(Palavra doTrecho, Palavra doNome) {
        if (comecoDe(doTrecho.busca()).equals(comecoDe(doNome.busca()))) {
            return true;
        }
        return doTrecho.grafia().length() >= LETRAS_DO_COMECO
                && doNome.grafia().length() >= LETRAS_DO_COMECO
                && comecoDe(doTrecho.grafia()).equals(comecoDe(doNome.grafia()));
    }

    private static String comecoDe(String texto) {
        return texto.substring(0, LETRAS_DO_COMECO);
    }
}
