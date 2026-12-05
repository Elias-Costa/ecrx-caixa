package br.com.caixasimples.pedidos.application;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Confere, sem modelo, o trecho que o modelo escreveu para cada item lido. A conferência na tela mostra o
 * trecho ao lado do item para o operador ver de onde ele veio; o modelo, porém, às vezes escreve o trecho
 * pelo nome do item que escolheu, e não pelo pedido, e o item trocado passa a parecer confirmado. Só uma
 * regra fora do modelo pega esse trecho.
 *
 * <p>Três regras, cada uma com o seu aviso, em texto de tela:
 *
 * <ol>
 *   <li>toda palavra do trecho, de três caracteres ou mais e que não seja só número, está entre as
 *       palavras do texto que foi ao modelo; a que não está foi escrita por ele;
 *   <li>alguma palavra do trecho é parecida com alguma do nome do item, pelo mesmo começo de três letras
 *       ou pelo mesmo começo na grafia simplificada; sem nenhuma, o item pode ser outro, e o trecho vazio
 *       não confirma nada;
 *   <li>quando o nome do item e o trecho têm tamanho na mesma dimensão, massa ou volume, algum valor é
 *       igual; o trecho sem tamanho é comparado pelo pedaço do pedido de onde veio, porque o modelo às vezes
 *       copia o nome do produto e deixa o tamanho para trás. É a troca de tamanho com o trecho copiado, que
 *       as outras duas deixam passar. O aviso cita o tamanho do pedido, que a tela não mostra quando ele só
 *       está no pedaço.
 * </ol>
 *
 * <p>A palavra é como no corte do catálogo que o aplicativo faz: separada por tudo o que não é letra nem
 * dígito, sem acento e em minúsculas. O aviso não é pendência: não esvazia a quantidade nem impede
 * incluir o item; a tela o traz desmarcado, e o operador o marca se estiver certo. A abreviação colada,
 * como xbacon para X-Bacon, sai com aviso, porque nenhuma palavra começa igual. O tamanho equivalente
 * também sai com aviso, como 2 litros lidos como dois de 1 litro, e a unidade de embalagem, como rolos,
 * fica fora da terceira regra.
 *
 * <p><strong>A grafia simplificada é cópia da do aplicativo</strong>, que a usa para escolher os itens do
 * catálogo que vão com o pedido. O arquivo de casos ao lado do corte, no aplicativo, é lido pelo teste de
 * cada lado: mudar uma cópia sem a outra quebra um dos dois.
 *
 * <p><strong>A divisão do pedido em pedaços é cópia da régua sem IA do eval</strong>, a ReferenciaSemIa,
 * que parte o pedido do mesmo jeito. Um teste divide as entradas do eval pelas duas e exige os mesmos
 * pedaços; a cópia, e não uma chamada, deixa a régua onde estava se o aviso mudar.
 */
public final class ConferenciaDoTrecho {

    static final String FORA_DO_PEDIDO = "O trecho não está assim no pedido.";
    static final String DIFERENTE_DO_ITEM = "O trecho não se parece com o nome do item.";

    /** O começo do terceiro aviso; depois dele vem o tamanho que o pedido traz e o ponto final. */
    static final String OUTRO_TAMANHO = "O pedido traz outro tamanho: ";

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
    private static final Pattern ESPACOS = Pattern.compile("\\s+");

    /**
     * A quebra de linha, o ponto e vírgula, o ponto e a vírgula fora de um número e a palavra e sozinha, como
     * a régua do eval parte o pedido. O ponto e a vírgula entre dois dígitos ficam, para 1,5 l continuar um
     * tamanho só.
     */
    private static final Pattern FIM_DE_PEDACO =
            Pattern.compile("\\R|;|(?<!\\d)[.,]|[.,](?!\\d)|(?<!\\S)[eE](?!\\S)");

    /**
     * Um número, com vírgula ou ponto decimal, e a unidade de massa ou de volume, com ou sem espaço, no texto
     * já sem acento e em minúsculas. O número não começa no meio de outro, e a unidade não continua em letra:
     * 2 lata e 1 gelo não são tamanho.
     */
    private static final Pattern TAMANHO = Pattern.compile(
            "(?<![\\d.,])(\\d+(?:[.,]\\d+)?)\\s*(kg|quilos?|gramas?|gr|g|ml|lts?|litros?|l)(?!\\p{L})");

    private enum Dimensao {
        MASSA, VOLUME
    }

    /** A dimensão e quantos gramas ou mililitros a unidade vale. */
    private record Unidade(Dimensao dimensao, BigDecimal fator) {
    }

    /** 1 kg vale 1.000 g, e 1 litro, 1.000 ml. */
    private static final BigDecimal MIL = new BigDecimal("1000");

    private static final Map<String, Unidade> UNIDADES = Map.ofEntries(
            Map.entry("g", new Unidade(Dimensao.MASSA, BigDecimal.ONE)),
            Map.entry("gr", new Unidade(Dimensao.MASSA, BigDecimal.ONE)),
            Map.entry("grama", new Unidade(Dimensao.MASSA, BigDecimal.ONE)),
            Map.entry("gramas", new Unidade(Dimensao.MASSA, BigDecimal.ONE)),
            Map.entry("kg", new Unidade(Dimensao.MASSA, MIL)),
            Map.entry("quilo", new Unidade(Dimensao.MASSA, MIL)),
            Map.entry("quilos", new Unidade(Dimensao.MASSA, MIL)),
            Map.entry("ml", new Unidade(Dimensao.VOLUME, BigDecimal.ONE)),
            Map.entry("l", new Unidade(Dimensao.VOLUME, MIL)),
            Map.entry("lt", new Unidade(Dimensao.VOLUME, MIL)),
            Map.entry("lts", new Unidade(Dimensao.VOLUME, MIL)),
            Map.entry("litro", new Unidade(Dimensao.VOLUME, MIL)),
            Map.entry("litros", new Unidade(Dimensao.VOLUME, MIL)));

    private record Palavra(String busca, String grafia) {
    }

    /**
     * Um tamanho achado no texto.
     *
     * @param valor   em gramas ou mililitros
     * @param escrito como o texto o escreveu, sem acento, em minúsculas e com um espaço só
     */
    private record Tamanho(Dimensao dimensao, BigDecimal valor, String escrito) {
    }

    /** Um pedaço do pedido e as palavras dele que contam nas regras. */
    private record Pedaco(String texto, Set<String> palavras) {
    }

    /** As palavras do texto que foi ao modelo, sem acento e em minúsculas, de qualquer tamanho. */
    private final Set<String> palavrasDoPedido;

    /** O texto que foi ao modelo partido em pedaços, na ordem do pedido. */
    private final List<Pedaco> pedacos;

    private ConferenciaDoTrecho(Set<String> palavrasDoPedido, List<Pedaco> pedacos) {
        this.palavrasDoPedido = palavrasDoPedido;
        this.pedacos = pedacos;
    }

    /**
     * @param pedido o texto que foi ao modelo, já sem o telefone e o e-mail: uma palavra que só existia
     *               no contato não chegou ao modelo, e o trecho que a traz não veio do pedido que ele leu
     */
    public static ConferenciaDoTrecho doPedido(String pedido) {
        String texto = pedido == null ? "" : pedido;
        Set<String> palavras = new HashSet<>();
        for (Palavra palavra : palavras(texto)) {
            palavras.add(palavra.busca());
        }
        List<Pedaco> pedacos = new ArrayList<>();
        for (String pedaco : pedacosDoPedido(texto)) {
            pedacos.add(new Pedaco(pedaco, buscas(palavrasQueContam(palavras(pedaco)))));
        }
        return new ConferenciaDoTrecho(palavras, List.copyOf(pedacos));
    }

    /**
     * O pedido partido como a régua do eval o parte: nos fins de pedaço, cada pedaço aparado, sem os em
     * branco. É público para o teste do eval que prende esta cópia à da régua.
     */
    public static List<String> pedacosDoPedido(String pedido) {
        List<String> pedacos = new ArrayList<>();
        for (String pedaco : FIM_DE_PEDACO.split(pedido == null ? "" : pedido)) {
            String aparado = pedaco.trim();
            if (!aparado.isEmpty()) {
                pedacos.add(aparado);
            }
        }
        return pedacos;
    }

    /**
     * @param trecho     o que o modelo escreveu como as palavras do pedido que deram o item
     * @param nomeDoItem o nome do item do catálogo que o modelo apontou
     * @return um aviso por regra que o trecho não passa, na ordem das regras; vazia quando passa nas três
     */
    public List<String> avisos(String trecho, String nomeDoItem) {
        String doTrechoEscrito = trecho == null ? "" : trecho;
        String doNomeEscrito = nomeDoItem == null ? "" : nomeDoItem;
        List<Palavra> doTrecho = palavrasQueContam(palavras(doTrechoEscrito));
        List<Palavra> doNome = palavrasQueContam(palavras(doNomeEscrito));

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
        List<Tamanho> tamanhosDoPedido = tamanhos(doTrechoEscrito);
        if (tamanhosDoPedido.isEmpty()) {
            tamanhosDoPedido = tamanhos(pedacoDe(doTrecho));
        }
        List<String> outrosTamanhos = tamanhosQueONomeNaoTem(tamanhosDoPedido, tamanhos(doNomeEscrito));
        if (!outrosTamanhos.isEmpty()) {
            avisos.add(OUTRO_TAMANHO + String.join(" ou ", outrosTamanhos) + ".");
        }
        return List.copyOf(avisos);
    }

    /**
     * O pedaço do pedido com mais palavras do trecho, de onde o trecho veio. No empate, o primeiro na ordem
     * do pedido; vazio quando nenhum pedaço tem palavra do trecho, e a terceira regra não diz nada.
     */
    private String pedacoDe(List<Palavra> doTrecho) {
        Set<String> procuradas = buscas(doTrecho);
        String escolhido = "";
        int maisPalavras = 0;
        for (Pedaco pedaco : pedacos) {
            int emComum = 0;
            for (String palavra : procuradas) {
                if (pedaco.palavras().contains(palavra)) {
                    emComum++;
                }
            }
            if (emComum > maisPalavras) {
                escolhido = pedaco.texto();
                maisPalavras = emComum;
            }
        }
        return escolhido;
    }

    /** Os tamanhos de massa e de volume do texto, na ordem em que aparecem. */
    private static List<Tamanho> tamanhos(String texto) {
        List<Tamanho> tamanhos = new ArrayList<>();
        Matcher achado = TAMANHO.matcher(paraBusca(texto));
        while (achado.find()) {
            Unidade unidade = UNIDADES.get(achado.group(2));
            BigDecimal valor = new BigDecimal(achado.group(1).replace(',', '.')).multiply(unidade.fator());
            tamanhos.add(new Tamanho(unidade.dimensao(), valor,
                    ESPACOS.matcher(achado.group()).replaceAll(" ")));
        }
        return tamanhos;
    }

    /**
     * Os tamanhos do pedido, como ele os escreveu e sem repetir, nas dimensões em que o nome do item também
     * tem tamanho e nenhum valor dos dois lados é igual. Vazia quando a terceira regra não diz nada: sem
     * tamanho de um dos lados na mesma dimensão, ou com algum igual.
     */
    private static List<String> tamanhosQueONomeNaoTem(List<Tamanho> doPedido, List<Tamanho> doItem) {
        Set<Dimensao> diferentes = EnumSet.noneOf(Dimensao.class);
        for (Dimensao dimensao : Dimensao.values()) {
            List<Tamanho> doPedidoNela = doPedido.stream().filter(t -> t.dimensao() == dimensao).toList();
            List<Tamanho> doItemNela = doItem.stream().filter(t -> t.dimensao() == dimensao).toList();
            boolean algumIgual = doPedidoNela.stream().anyMatch(dePedido -> doItemNela.stream()
                    .anyMatch(deItem -> dePedido.valor().compareTo(deItem.valor()) == 0));
            if (!doPedidoNela.isEmpty() && !doItemNela.isEmpty() && !algumIgual) {
                diferentes.add(dimensao);
            }
        }
        Set<String> escritos = new LinkedHashSet<>();
        for (Tamanho tamanho : doPedido) {
            if (diferentes.contains(tamanho.dimensao())) {
                escritos.add(tamanho.escrito());
            }
        }
        return List.copyOf(escritos);
    }

    private static Set<String> buscas(List<Palavra> palavras) {
        Set<String> buscas = new HashSet<>();
        for (Palavra palavra : palavras) {
            buscas.add(palavra.busca());
        }
        return buscas;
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
     * As que contam nas regras: três caracteres ou mais, como no corte, e não só número. O número do trecho
     * é a quantidade ou o tamanho, e não diz qual é o item; o tamanho tem a terceira regra.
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
