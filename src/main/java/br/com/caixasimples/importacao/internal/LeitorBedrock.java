package br.com.caixasimples.importacao.internal;

import br.com.caixasimples.importacao.application.ModeloDeLinguagem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.ImageBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ImageFormat;
import software.amazon.awssdk.services.bedrockruntime.model.ImageSource;
import software.amazon.awssdk.services.bedrockruntime.model.InferenceConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.OutputConfig;
import software.amazon.awssdk.services.bedrockruntime.model.OutputFormat;
import software.amazon.awssdk.services.bedrockruntime.model.OutputFormatStructure;
import software.amazon.awssdk.services.bedrockruntime.model.OutputFormatType;
import software.amazon.awssdk.services.bedrockruntime.model.SystemContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.TokenUsage;

/**
 * O modelo no Amazon Bedrock, em São Paulo, pela API de conversa do SDK, com a saída estruturada pelo
 * schema do pedido.
 *
 * <p><strong>O dado não sai do país, e este adaptador recusa o que o mandaria para fora.</strong> O
 * cliente tem de estar na região de São Paulo, e o modelo tem de ser chamado pelo id do modelo base. O
 * id de um perfil de inferência entre regiões, que começa pela geografia, como {@code us.} ou
 * {@code global.}, roteia o pedido para outra região, e o ARN de um perfil pode apontar para qualquer
 * uma. A regra é positiva, uma lista de fornecedores de modelo base, para um prefixo novo de geografia
 * também ser recusado. A recusa acontece ao subir a aplicação, antes de qualquer pedido.
 *
 * <p>A primeira chamada com um schema novo pode levar uns noventa segundos, que o Bedrock gasta
 * compilando a gramática da saída e guarda por um dia; o tempo de espera da configuração cobre isso.
 */
class LeitorBedrock implements ModeloDeLinguagem, AutoCloseable {

    /** Os fornecedores com modelo In-Region em São Paulo que aceitam a saída estruturada. */
    static final Set<String> FORNECEDORES_DE_MODELO_BASE =
            Set.of("mistral", "google", "qwen", "nvidia", "openai", "deepseek");

    private static final BigDecimal UM_MILHAO = BigDecimal.valueOf(1_000_000);

    private final BedrockRuntimeClient bedrock;
    private final String modeloId;
    private final BigDecimal precoDeEntrada;
    private final BigDecimal precoDeSaida;

    /**
     * @param precoDeEntrada dólar por milhão de tokens de entrada; nulo quando não configurado
     * @param precoDeSaida   dólar por milhão de tokens de saída; nulo quando não configurado
     * @throws IllegalStateException se o cliente não está em São Paulo ou o id não é de modelo base
     */
    LeitorBedrock(BedrockRuntimeClient bedrock, String modeloId, BigDecimal precoDeEntrada,
            BigDecimal precoDeSaida) {
        this.bedrock = Objects.requireNonNull(bedrock, "cliente do Bedrock nao pode ser nulo");
        Region regiao = bedrock.serviceClientConfiguration().region();
        if (!Region.SA_EAST_1.equals(regiao)) {
            throw new IllegalStateException("O Bedrock precisa estar em " + Region.SA_EAST_1
                    + ", onde o dado fica no país; o cliente está em " + regiao + ".");
        }
        this.modeloId = exigirModeloBase(modeloId);
        this.precoDeEntrada = precoDeEntrada;
        this.precoDeSaida = precoDeSaida;
    }

    /**
     * @return o id aparado
     * @throws IllegalStateException se o id é um ARN, um perfil de inferência ou de fornecedor fora da
     *                               lista
     */
    static String exigirModeloBase(String modeloId) {
        String id = modeloId == null ? "" : modeloId.trim();
        int ponto = id.indexOf('.');
        String fornecedor = ponto < 0 ? "" : id.substring(0, ponto);
        if (id.startsWith("arn:") || !FORNECEDORES_DE_MODELO_BASE.contains(fornecedor)) {
            throw new IllegalStateException("O modelo do Bedrock precisa ser chamado pelo id do modelo"
                    + " base, como mistral.ministral-3-14b-instruct, de um destes fornecedores: "
                    + FORNECEDORES_DE_MODELO_BASE + ". Um perfil de inferência entre regiões, como os"
                    + " que começam por us. ou global., manda o pedido para fora do país. Recebido: "
                    + id);
        }
        return id;
    }

    @Override
    public boolean ligado() {
        return true;
    }

    @Override
    public String nome() {
        return "bedrock:" + modeloId;
    }

    @Override
    public BigDecimal custoEmDolar(int tokensDeEntrada, int tokensDeSaida) {
        if (precoDeEntrada == null || precoDeSaida == null) {
            return null;
        }
        return precoDeEntrada.multiply(BigDecimal.valueOf(tokensDeEntrada))
                .add(precoDeSaida.multiply(BigDecimal.valueOf(tokensDeSaida)))
                .divide(UM_MILHAO, 6, RoundingMode.HALF_UP);
    }

    @Override
    public RespostaDoModelo ler(PedidoAoModelo pedido) {
        ConverseResponse resposta;
        try {
            resposta = bedrock.converse(pedidoDeConversa(pedido));
        } catch (ApiCallTimeoutException | ApiCallAttemptTimeoutException esgotado) {
            throw new FalhaDoModelo(FalhaDoModelo.Motivo.TEMPO_ESGOTADO,
                    "o Bedrock nao respondeu no tempo", esgotado);
        } catch (SdkException recusa) {
            // O nome da exceção diz o tipo da recusa, como limite de vazão ou modelo indisponível; a
            // mensagem do SDK não vai ao log, porque pode repetir parte do pedido.
            throw new FalhaDoModelo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR,
                    "o Bedrock recusou o pedido: " + recusa.getClass().getSimpleName(), recusa);
        }
        String texto = textoDa(resposta);
        if (texto == null) {
            throw new FalhaDoModelo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR,
                    "o Bedrock respondeu sem texto", null);
        }
        TokenUsage uso = resposta.usage();
        return new RespostaDoModelo(texto, uso == null ? null : uso.inputTokens(),
                uso == null ? null : uso.outputTokens());
    }

    /** O pedido ao Converse: a instrução no sistema, a foto antes da frase, e o schema na saída. */
    ConverseRequest pedidoDeConversa(PedidoAoModelo pedido) {
        List<ContentBlock> conteudo = new ArrayList<>();
        if (pedido.jpeg() != null) {
            conteudo.add(ContentBlock.fromImage(ImageBlock.builder()
                    .format(ImageFormat.JPEG)
                    .source(ImageSource.fromBytes(SdkBytes.fromByteArray(pedido.jpeg())))
                    .build()));
        }
        conteudo.add(ContentBlock.fromText(pedido.mensagem()));
        return ConverseRequest.builder()
                .modelId(modeloId)
                .system(SystemContentBlock.fromText(pedido.instrucao()))
                .messages(Message.builder().role(ConversationRole.USER).content(conteudo).build())
                .inferenceConfig(InferenceConfiguration.builder()
                        .maxTokens(pedido.tokensDeSaida())
                        .temperature(0f)
                        .build())
                .outputConfig(OutputConfig.builder()
                        .textFormat(OutputFormat.builder()
                                .type(OutputFormatType.JSON_SCHEMA)
                                .structure(OutputFormatStructure.fromJsonSchema(esquema -> esquema
                                        .name("rascunho_do_catalogo")
                                        .schema(pedido.esquemaJson())))
                                .build())
                        .build())
                .build();
    }

    private static String textoDa(ConverseResponse resposta) {
        if (resposta.output() == null || resposta.output().message() == null) {
            return null;
        }
        for (ContentBlock bloco : resposta.output().message().content()) {
            if (bloco.text() != null) {
                return bloco.text();
            }
        }
        return null;
    }

    @Override
    public void close() {
        bedrock.close();
    }
}
