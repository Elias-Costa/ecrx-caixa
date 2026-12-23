package br.com.caixasimples.fiscal.internal;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * A leitura dos dois arquivos oficiais, com cada linha conferida antes de qualquer gravação.
 *
 * <p>Uma linha fora da forma recusa o arquivo inteiro, com o código dela na mensagem. Importar as outras
 * deixaria a tabela pela metade sem ninguém perceber, e a linha recusada pareceria ter saído da tabela
 * oficial.
 */
final class LeituraDasTabelas {

    private static final Pattern CODIGO_DA_NCM = Pattern.compile("[0-9]{2,8}");
    private static final Pattern CODIGO_DA_CLASSIFICACAO = Pattern.compile("[0-9]{6}");
    private static final Pattern CST = Pattern.compile("[0-9]{3}");

    /** O calendário estrito recusa 31/02, que o padrão trocaria pelo último dia do mês. */
    private static final DateTimeFormatter DIA_MES_ANO =
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);

    /** Como a tabela NCM escreve que o código continua em vigor. */
    private static final LocalDate SEM_FIM = LocalDate.of(9999, 12, 31);

    private static final Pattern ITALICO_OU_SUBSCRITO = Pattern.compile("</?(?:i|sub)>");
    private static final Pattern SOBRESCRITO = Pattern.compile("<sup>([^<]*)</sup>");
    private static final Pattern MARCA = Pattern.compile("[<>]");
    private static final String NORMAIS = "0123456789- ";
    private static final String SOBRESCRITOS = "⁰¹²³⁴⁵⁶⁷⁸⁹⁻ ";

    private static final BigDecimal CEM = BigDecimal.valueOf(100);

    /** O número lido como decimal exato, e não como ponto flutuante. */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private LeituraDasTabelas() {
    }

    /**
     * O JSON que o Portal Único do comércio exterior publica.
     *
     * @throws IllegalArgumentException se o arquivo não tem a forma esperada
     */
    static List<NcmEntity.Dados> ncm(byte[] arquivo) {
        return linhas(arquivo, "Nomenclaturas", "Codigo", LeituraDasTabelas::linhaDaNcm);
    }

    /**
     * O JSON que o script de extração monta a partir da página oficial.
     *
     * @throws IllegalArgumentException se o arquivo não tem a forma esperada
     */
    static List<ClassificacaoTributariaEntity.Dados> classificacao(byte[] arquivo) {
        return linhas(arquivo, "classificacoes", "codigo",
                LeituraDasTabelas::linhaDaClassificacao);
    }

    private static NcmEntity.Dados linhaDaNcm(JsonNode linha) {
        String codigo = texto(linha, "Codigo", 10).replace(".", "");
        exigir(CODIGO_DA_NCM.matcher(codigo).matches(), "Codigo não tem de 2 a 8 dígitos");
        LocalDate fim = data(linha, "Data_Fim", DIA_MES_ANO);
        return new NcmEntity.Dados(codigo, semMarcas(texto(linha, "Descricao", 2000)),
                data(linha, "Data_Inicio", DIA_MES_ANO), SEM_FIM.equals(fim) ? null : fim);
    }

    private static ClassificacaoTributariaEntity.Dados linhaDaClassificacao(JsonNode linha) {
        String codigo = texto(linha, "codigo", 6);
        exigir(CODIGO_DA_CLASSIFICACAO.matcher(codigo).matches(), "codigo não tem 6 dígitos");
        String cst = texto(linha, "cst", 3);
        exigir(CST.matcher(cst).matches(), "cst não tem 3 dígitos");
        exigir(codigo.startsWith(cst), "codigo não começa pelo cst");
        return new ClassificacaoTributariaEntity.Dados(codigo, cst,
                texto(linha, "descricaoDoCst", 120),
                texto(linha, "nome", 300),
                texto(linha, "descricao", 2000),
                porcentagem(linha, "reducaoDoIbs"),
                porcentagem(linha, "reducaoDaCbs"),
                simOuNao(linha, "valeNaNfe"),
                simOuNao(linha, "valeNaNfce"),
                simOuNao(linha, "valeNaNfse"),
                data(linha, "inicioDaVigencia", DateTimeFormatter.ISO_LOCAL_DATE),
                ausente(linha, "fimDaVigencia") ? null
                        : data(linha, "fimDaVigencia", DateTimeFormatter.ISO_LOCAL_DATE),
                data(linha, "publicadaEm", DateTimeFormatter.ISO_LOCAL_DATE),
                ausente(linha, "linkDaLei") ? null : texto(linha, "linkDaLei", 300));
    }

    private static <D extends LinhaOficial.Dados> List<D> linhas(byte[] arquivo, String lista,
            String campoDoCodigo, Function<JsonNode, D> leitura) {
        JsonNode publicadas;
        try {
            publicadas = JSON.readTree(arquivo).get(lista);
        } catch (JacksonException ilegivel) {
            throw new IllegalArgumentException("O arquivo não é um JSON válido", ilegivel);
        }
        if (publicadas == null || !publicadas.isArray() || publicadas.isEmpty()) {
            throw new IllegalArgumentException("O arquivo não tem a lista " + lista);
        }
        List<D> lidas = new ArrayList<>(publicadas.size());
        Set<String> codigos = new HashSet<>();
        for (int posicao = 0; posicao < publicadas.size(); posicao++) {
            JsonNode linha = publicadas.get(posicao);
            try {
                D lida = leitura.apply(linha);
                exigir(codigos.add(lida.codigo()), "código repetido");
                lidas.add(lida);
            } catch (IllegalArgumentException foraDaForma) {
                throw new IllegalArgumentException("Linha " + (posicao + 1) + ", código "
                        + linha.path(campoDoCodigo).asString("ausente") + ": "
                        + foraDaForma.getMessage(), foraDaForma);
            }
        }
        return List.copyOf(lidas);
    }

    /**
     * A tabela NCM traz marcas de HTML na descrição. O itálico sai. O subscrito vira algarismo comum,
     * como se escreve e se procura B12 ou SiO2. O sobrescrito vira o caractere próprio: sem ele, dez
     * elevado a menos seis se leria 10-6. Qualquer outra marca recusa o arquivo.
     */
    private static String semMarcas(String descricao) {
        String semItalico = ITALICO_OU_SUBSCRITO.matcher(descricao).replaceAll("");
        String limpa = SOBRESCRITO.matcher(semItalico).replaceAll(LeituraDasTabelas::sobrescrito);
        exigir(!MARCA.matcher(limpa).find(), "Descricao com marca desconhecida");
        return limpa.trim();
    }

    private static String sobrescrito(MatchResult marca) {
        StringBuilder convertido = new StringBuilder();
        for (char caractere : marca.group(1).toCharArray()) {
            int posicao = NORMAIS.indexOf(caractere);
            exigir(posicao >= 0, "Descricao com sobrescrito desconhecido");
            convertido.append(SOBRESCRITOS.charAt(posicao));
        }
        return convertido.toString();
    }

    private static String texto(JsonNode linha, String campo, int limite) {
        JsonNode valor = linha.get(campo);
        exigir(valor != null && valor.isString() && !valor.stringValue().isBlank(),
                campo + " ausente ou sem texto");
        String texto = valor.stringValue().trim();
        exigir(texto.length() <= limite, campo + " com mais de " + limite + " caracteres");
        return texto;
    }

    private static LocalDate data(JsonNode linha, String campo, DateTimeFormatter formato) {
        try {
            return LocalDate.parse(texto(linha, campo, 10), formato);
        } catch (DateTimeException invalida) {
            throw new IllegalArgumentException(campo + " não é uma data", invalida);
        }
    }

    private static BigDecimal porcentagem(JsonNode linha, String campo) {
        JsonNode valor = linha.get(campo);
        exigir(valor != null && valor.isNumber(), campo + " ausente ou sem número");
        BigDecimal lida = valor.decimalValue();
        exigir(lida.signum() >= 0 && lida.compareTo(CEM) <= 0, campo + " fora de 0 a 100");
        exigir(lida.stripTrailingZeros().scale() <= 2, campo + " com mais de duas casas");
        return lida.setScale(2);
    }

    private static boolean simOuNao(JsonNode linha, String campo) {
        JsonNode valor = linha.get(campo);
        exigir(valor != null && valor.isBoolean(), campo + " ausente ou sem verdadeiro ou falso");
        return valor.booleanValue();
    }

    private static boolean ausente(JsonNode linha, String campo) {
        JsonNode valor = linha.get(campo);
        return valor == null || valor.isNull();
    }

    private static void exigir(boolean confere, String problema) {
        if (!confere) {
            throw new IllegalArgumentException(problema);
        }
    }
}
