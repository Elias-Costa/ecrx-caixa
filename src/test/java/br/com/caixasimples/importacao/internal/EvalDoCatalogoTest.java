package br.com.caixasimples.importacao.internal;

import br.com.caixasimples.importacao.application.InstrucaoDaLeitura;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem.FalhaDoModelo;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem.PedidoAoModelo;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem.RespostaDoModelo;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.ForaDoSchemaException;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.ItemDoRascunho;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * O eval da leitura do catálogo: cada entrada com os itens esperados passa pelo mesmo adaptador e pela
 * mesma validação do recurso, e o resultado mede item encontrado, item inventado, preço exato, tipo,
 * tokens, custo e tempo.
 *
 * <p><strong>Fora da suíte padrão.</strong> Chama um modelo de verdade, leva minutos e, no Bedrock, custa;
 * sem a propriedade {@code eval.alvo}, o teste é pulado. Rodado à mão, por exemplo:
 *
 * <pre>
 * ./mvnw -B -ntp test -Dtest=EvalDoCatalogoTest -Deval.alvo=ollama -Deval.modelo=ministral-3:8b
 * ./mvnw -B -ntp test -Dtest=EvalDoCatalogoTest -Deval.alvo=bedrock
 *     -Deval.modelo=mistral.ministral-3-14b-instruct -Deval.preco-entrada=0.24 -Deval.preco-saida=0.24
 *     -Deval.privado=C:/caminho/da/pasta/com/as/fotos/reais
 * </pre>
 *
 * <p>As entradas públicas ficam em {@code eval/catalogo/entradas}: cada uma é um {@code .txt} ou uma
 * foto, ao lado do {@code .esperado.json} de mesmo nome. A foto passa pela mesma redução do aplicativo,
 * o lado maior em 1540 pixels e o JPEG em até 400 KB, para o modelo ler o que leria no balcão. A pasta
 * privada, fora do repositório, tem o mesmo formato; dela, o detalhe por entrada fica na própria pasta,
 * e o arquivo publicado leva só o agregado.
 *
 * <p>Um item esperado conta como encontrado quando o nome lido, sem acento, maiúscula nem pontuação, é
 * igual ao esperado ou um contém o outro: o modelo que escreve Pão francês unidade para Pão francês
 * encontrou o item. Cada item lido casa com um esperado só, e o que sobra conta como inventado.
 */
@EnabledIfSystemProperty(named = "eval.alvo", matches = "ollama|bedrock")
class EvalDoCatalogoTest {

    private static final Path ENTRADAS = Path.of("eval", "catalogo", "entradas");
    private static final Path RESULTADOS = Path.of("eval", "catalogo", "resultados");
    private static final int LADO_MAXIMO = 1540;
    private static final int TAMANHO_ALVO = 400 * 1024;

    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .build();

    @Test
    void rodarOEval() throws Exception {
        String alvo = System.getProperty("eval.alvo");
        ModeloDeLinguagem modelo = modelo(alvo);
        int rodadas = Integer.parseInt(System.getProperty("eval.rodadas", "1"));

        Map<String, Object> publicado = new LinkedHashMap<>();
        publicado.put("data", LocalDate.now().toString());
        publicado.put("modelo", modelo.nome());
        publicado.put("rodadas", rodadas);
        List<Map<String, Object>> publicas = rodar(modelo, ENTRADAS, rodadas);
        publicado.put("agregado", agregar(publicas));
        publicado.put("entradas", publicas);

        String privada = System.getProperty("eval.privado", "");
        if (!privada.isBlank()) {
            Path pasta = Path.of(privada);
            List<Map<String, Object>> privadas = rodar(modelo, pasta, rodadas);
            publicado.put("agregadoDaPastaPrivada", agregar(privadas));
            Path detalhe = pasta.resolve("resultados").resolve(nomeDoArquivo(modelo));
            Files.createDirectories(detalhe.getParent());
            Files.writeString(detalhe, JSON.writeValueAsString(Map.of("modelo", modelo.nome(),
                    "agregado", agregar(privadas), "entradas", privadas)));
            System.out.println("detalhe da pasta privada em " + detalhe.toAbsolutePath());
        }

        Files.createDirectories(RESULTADOS);
        Path arquivo = RESULTADOS.resolve(nomeDoArquivo(modelo));
        Files.writeString(arquivo, JSON.writeValueAsString(publicado));
        System.out.println("resultado em " + arquivo.toAbsolutePath());
        System.out.println(JSON.writeValueAsString(publicado.get("agregado")));
    }

    private static ModeloDeLinguagem modelo(String alvo) {
        String modelo = System.getProperty("eval.modelo", "");
        if ("ollama".equals(alvo)) {
            return new LeitorOllama(ConfiguracaoDaImportacao.clienteDoOllama(
                    System.getProperty("eval.ollama-url", "http://localhost:11434")),
                    modelo.isBlank() ? ConfiguracaoDaImportacao.MODELO_LOCAL_PADRAO : modelo);
        }
        return new LeitorBedrock(ConfiguracaoDaImportacao.clienteDoBedrock(), modelo,
                ConfiguracaoDaImportacao.preco(System.getProperty("eval.preco-entrada")),
                ConfiguracaoDaImportacao.preco(System.getProperty("eval.preco-saida")));
    }

    private static String nomeDoArquivo(ModeloDeLinguagem modelo) {
        return LocalDate.now() + "-" + modelo.nome().replaceAll("[^A-Za-z0-9.-]+", "_") + ".json";
    }

    private static List<Map<String, Object>> rodar(ModeloDeLinguagem modelo, Path pasta, int rodadas)
            throws IOException {
        List<Path> esperados;
        try (Stream<Path> arquivos = Files.list(pasta)) {
            esperados = arquivos.filter(arquivo -> arquivo.getFileName().toString()
                    .endsWith(".esperado.json")).sorted().toList();
        }
        List<Map<String, Object>> resultados = new ArrayList<>();
        for (Path esperado : esperados) {
            String nome = esperado.getFileName().toString().replace(".esperado.json", "");
            Path entrada = entradaDe(pasta, nome);
            for (int rodada = 1; rodada <= rodadas; rodada++) {
                resultados.add(medir(modelo, nome, entrada, JSON.readTree(esperado.toFile()), rodada));
            }
        }
        return resultados;
    }

    private static Path entradaDe(Path pasta, String nome) {
        for (String extensao : List.of(".txt", ".jpg", ".jpeg", ".png")) {
            Path candidata = pasta.resolve(nome + extensao);
            if (Files.exists(candidata)) {
                return candidata;
            }
        }
        throw new IllegalStateException("sem entrada para " + nome + " em " + pasta);
    }

    private static Map<String, Object> medir(ModeloDeLinguagem modelo, String nome, Path entrada,
            JsonNode esperado, int rodada) throws IOException {
        boolean texto = entrada.getFileName().toString().endsWith(".txt");
        PedidoAoModelo pedido = texto
                ? new PedidoAoModelo(InstrucaoDaLeitura.INSTRUCAO, InstrucaoDaLeitura.ESQUEMA_JSON,
                        InstrucaoDaLeitura.TOKENS_DE_SAIDA,
                        InstrucaoDaLeitura.pedidoDoTexto(Files.readString(entrada, StandardCharsets.UTF_8)
                                .trim()), null)
                : new PedidoAoModelo(InstrucaoDaLeitura.INSTRUCAO, InstrucaoDaLeitura.ESQUEMA_JSON,
                        InstrucaoDaLeitura.TOKENS_DE_SAIDA, InstrucaoDaLeitura.PEDIDO_DA_FOTO,
                        comoOAplicativo(Files.readAllBytes(entrada)));

        Map<String, Object> resultado = new LinkedHashMap<>();
        resultado.put("entrada", nome);
        resultado.put("rodada", rodada);
        JsonNode itensEsperados = esperado.path("itens");
        resultado.put("esperados", itensEsperados.size());

        long inicio = System.nanoTime();
        RespostaDoModelo resposta;
        try {
            resposta = modelo.ler(pedido);
        } catch (FalhaDoModelo falha) {
            resultado.put("falha", falha.motivo().name());
            resultado.put("ms", (System.nanoTime() - inicio) / 1_000_000);
            return resultado;
        }
        resultado.put("ms", (System.nanoTime() - inicio) / 1_000_000);
        resultado.put("tokensDeEntrada", resposta.tokensDeEntrada());
        resultado.put("tokensDeSaida", resposta.tokensDeSaida());
        if (resposta.tokensDeEntrada() != null && resposta.tokensDeSaida() != null) {
            resultado.put("custoEmDolar",
                    modelo.custoEmDolar(resposta.tokensDeEntrada(), resposta.tokensDeSaida()));
        }

        List<ItemDoRascunho> lidos;
        try {
            lidos = ValidacaoDoRascunho.validar(resposta.json()).itens();
        } catch (ForaDoSchemaException fora) {
            resultado.put("falha", "FORA_DO_SCHEMA");
            return resultado;
        }

        List<ItemDoRascunho> livres = new ArrayList<>(lidos);
        int encontrados = 0;
        int precoExato = 0;
        int tipoAvaliado = 0;
        int tipoCerto = 0;
        List<String> faltaram = new ArrayList<>();
        for (JsonNode item : itensEsperados) {
            String nomeEsperado = paraComparar(item.path("nome").asString());
            ItemDoRascunho achado = livres.stream()
                    .filter(lido -> casa(paraComparar(lido.nome()), nomeEsperado))
                    .findFirst().orElse(null);
            if (achado == null) {
                faltaram.add(item.path("nome").asString());
                continue;
            }
            livres.remove(achado);
            encontrados++;
            BigDecimal preco = item.path("preco").isNumber() ? item.path("preco").decimalValue() : null;
            if (preco != null && achado.preco() != null && preco.compareTo(achado.preco()) == 0) {
                precoExato++;
            }
            // O item sem tipo esperado é ambíguo, como o pudim, e não entra na conta do tipo.
            if (item.path("tipo").isString()) {
                tipoAvaliado++;
                if (item.path("tipo").asString().equals(achado.tipo().name())) {
                    tipoCerto++;
                }
            }
        }
        resultado.put("lidos", lidos.size());
        resultado.put("encontrados", encontrados);
        resultado.put("inventados", livres.size());
        resultado.put("precoExato", precoExato);
        resultado.put("tipoAvaliado", tipoAvaliado);
        resultado.put("tipoCerto", tipoCerto);
        resultado.put("faltaram", faltaram);
        resultado.put("inventadosLidos", livres.stream().map(ItemDoRascunho::nome).toList());
        return resultado;
    }

    private static Map<String, Object> agregar(List<Map<String, Object>> resultados) {
        long esperados = soma(resultados, "esperados");
        long encontrados = soma(resultados, "encontrados");
        long tempo = soma(resultados, "ms");
        BigDecimal custo = resultados.stream()
                .map(resultado -> (BigDecimal) resultado.get("custoEmDolar"))
                .filter(valor -> valor != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, Object> agregado = new LinkedHashMap<>();
        agregado.put("leituras", resultados.size());
        agregado.put("falhas", resultados.stream().filter(resultado -> resultado.containsKey("falha"))
                .count());
        agregado.put("itensEsperados", esperados);
        agregado.put("encontrados", encontrados);
        agregado.put("taxaDeEncontrados", taxa(encontrados, esperados));
        agregado.put("inventados", soma(resultados, "inventados"));
        agregado.put("taxaDePrecoExato", taxa(soma(resultados, "precoExato"), encontrados));
        agregado.put("taxaDeTipoCerto",
                taxa(soma(resultados, "tipoCerto"), soma(resultados, "tipoAvaliado")));
        agregado.put("tokensDeEntrada", soma(resultados, "tokensDeEntrada"));
        agregado.put("tokensDeSaida", soma(resultados, "tokensDeSaida"));
        agregado.put("custoEmDolar", custo);
        agregado.put("msPorLeitura", resultados.isEmpty() ? 0 : tempo / resultados.size());
        return agregado;
    }

    private static long soma(List<Map<String, Object>> resultados, String campo) {
        return resultados.stream().map(resultado -> resultado.get(campo))
                .filter(valor -> valor instanceof Number)
                .mapToLong(valor -> ((Number) valor).longValue()).sum();
    }

    private static BigDecimal taxa(long parte, long todo) {
        return todo == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(parte).divide(BigDecimal.valueOf(todo), 3, RoundingMode.HALF_UP);
    }

    /** Sem acento, sem maiúscula, sem pontuação e com um espaço só entre as palavras. */
    static String paraComparar(String nome) {
        String semAcento = Normalizer.normalize(nome == null ? "" : nome, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return semAcento.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    static boolean casa(String lido, String esperado) {
        return !lido.isEmpty() && !esperado.isEmpty()
                && (lido.equals(esperado) || lido.contains(esperado) || esperado.contains(lido));
    }

    /**
     * A foto como o aplicativo a manda: o lado maior em até 1540 pixels e o JPEG com a qualidade
     * descendo de 0,85 a 0,5 até caber em 400 KB; se ainda não couber, o lado encolhe 20%.
     */
    static byte[] comoOAplicativo(byte[] original) throws IOException {
        BufferedImage imagem = ImageIO.read(new ByteArrayInputStream(original));
        if (imagem == null) {
            throw new IllegalStateException("a entrada não é uma imagem que o Java leia");
        }
        double escala = Math.min(1.0, (double) LADO_MAXIMO / Math.max(imagem.getWidth(),
                imagem.getHeight()));
        while (true) {
            BufferedImage reduzida = redimensionar(imagem, escala);
            for (int qualidade = 85; qualidade >= 50; qualidade -= 5) {
                byte[] jpeg = jpeg(reduzida, qualidade / 100f);
                if (jpeg.length <= TAMANHO_ALVO) {
                    return jpeg;
                }
            }
            escala *= 0.8;
        }
    }

    private static BufferedImage redimensionar(BufferedImage imagem, double escala) {
        int largura = Math.max(1, (int) Math.round(imagem.getWidth() * escala));
        int altura = Math.max(1, (int) Math.round(imagem.getHeight() * escala));
        BufferedImage destino = new BufferedImage(largura, altura, BufferedImage.TYPE_INT_RGB);
        Graphics2D pincel = destino.createGraphics();
        pincel.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        pincel.drawImage(imagem, 0, 0, largura, altura, null);
        pincel.dispose();
        return destino;
    }

    private static byte[] jpeg(BufferedImage imagem, float qualidade) throws IOException {
        ImageWriter escritor = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam parametros = escritor.getDefaultWriteParam();
        parametros.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        parametros.setCompressionQuality(qualidade);
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream fluxo = new MemoryCacheImageOutputStream(saida)) {
            escritor.setOutput(fluxo);
            escritor.write(null, new IIOImage(imagem, null, null), parametros);
        } finally {
            escritor.dispose();
        }
        return saida.toByteArray();
    }
}
