package br.com.caixasimples.importacao.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import br.com.caixasimples.importacao.application.InstrucaoDaLeitura;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem.FalhaDoModelo;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem.PedidoAoModelo;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem.RespostaDoModelo;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeServiceClientConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseOutput;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.ImageFormat;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.OutputFormatType;
import software.amazon.awssdk.services.bedrockruntime.model.ThrottlingException;
import software.amazon.awssdk.services.bedrockruntime.model.TokenUsage;

/**
 * O adaptador do Bedrock sem rede: um cliente falso na região escolhida, que guarda o pedido e devolve
 * a resposta combinada.
 */
class LeitorBedrockTest {

    private static final String MODELO_BASE = "mistral.ministral-3-14b-instruct";

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};

    @Test
    @DisplayName("o cliente fora de São Paulo é recusado ao montar o adaptador")
    void recusaRegiaoForaDeSaoPaulo() {
        for (Region fora : new Region[] {Region.US_EAST_1, Region.US_WEST_2, Region.EU_WEST_1}) {
            assertThatExceptionOfType(IllegalStateException.class)
                    .isThrownBy(() -> new LeitorBedrock(new BedrockFalso(fora, pedido -> null),
                            MODELO_BASE, null, null))
                    .withMessageContaining("sa-east-1")
                    .withMessageContaining(fora.id());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "us.mistral.ministral-3-14b-instruct",
        "global.mistral.ministral-3-14b-instruct",
        "eu.mistral.pixtral-large",
        "apac.google.gemma-3-12b-it",
        "sa.mistral.ministral-3-14b-instruct",
        "arn:aws:bedrock:sa-east-1:123456789012:inference-profile/mistral.ministral",
        "anthropic.claude-qualquer",
        "ministral-3-14b",
        ""})
    @DisplayName("perfil de inferência, ARN e fornecedor fora da lista são recusados")
    void recusaQuemNaoEModeloBase(String id) {
        assertThatExceptionOfType(IllegalStateException.class)
                .isThrownBy(() -> new LeitorBedrock(new BedrockFalso(Region.SA_EAST_1, pedido -> null),
                        id, null, null))
                .withMessageContaining("modelo base");
    }

    @ParameterizedTest
    @ValueSource(strings = {"mistral.ministral-3-14b-instruct", "mistral.mistral-large-3",
        "google.gemma-3-12b-it", "qwen.qwen3-vl"})
    @DisplayName("o id de modelo base de fornecedor da lista é aceito em São Paulo")
    void aceitaModeloBase(String id) {
        LeitorBedrock leitor = new LeitorBedrock(new BedrockFalso(Region.SA_EAST_1, pedido -> null),
                id, null, null);

        assertThat(leitor.nome()).isEqualTo("bedrock:" + id);
    }

    @Test
    @DisplayName("o pedido leva a instrução no sistema, a foto em JPEG, o schema na saída e temperatura zero")
    void montaOPedido() {
        ConverseRequest[] recebido = new ConverseRequest[1];
        LeitorBedrock leitor = new LeitorBedrock(new BedrockFalso(Region.SA_EAST_1, pedido -> {
            recebido[0] = pedido;
            return resposta("{\"itens\": []}", 3100, 40);
        }), MODELO_BASE, null, null);

        RespostaDoModelo resposta = leitor.ler(pedidoComFoto());

        ConverseRequest pedido = recebido[0];
        assertThat(pedido.modelId()).isEqualTo(MODELO_BASE);
        assertThat(pedido.system()).singleElement()
                .satisfies(bloco -> assertThat(bloco.text()).isEqualTo(InstrucaoDaLeitura.INSTRUCAO));
        assertThat(pedido.messages()).singleElement().satisfies(mensagem -> {
            assertThat(mensagem.role()).isEqualTo(ConversationRole.USER);
            assertThat(mensagem.content()).hasSize(2);
            assertThat(mensagem.content().get(0).image().format()).isEqualTo(ImageFormat.JPEG);
            assertThat(mensagem.content().get(0).image().source().bytes().asByteArray()).isEqualTo(JPEG);
            assertThat(mensagem.content().get(1).text()).isEqualTo(InstrucaoDaLeitura.PEDIDO_DA_FOTO);
        });
        assertThat(pedido.inferenceConfig().temperature()).isZero();
        assertThat(pedido.inferenceConfig().maxTokens()).isEqualTo(InstrucaoDaLeitura.TOKENS_DE_SAIDA);
        assertThat(pedido.outputConfig().textFormat().type()).isEqualTo(OutputFormatType.JSON_SCHEMA);
        assertThat(pedido.outputConfig().textFormat().structure().jsonSchema().schema())
                .isEqualTo(InstrucaoDaLeitura.ESQUEMA_JSON);
        assertThat(resposta).isEqualTo(new RespostaDoModelo("{\"itens\": []}", 3100, 40));
    }

    @Test
    @DisplayName("o texto colado vai sem bloco de imagem")
    void textoSemImagem() {
        ConverseRequest[] recebido = new ConverseRequest[1];
        LeitorBedrock leitor = new LeitorBedrock(new BedrockFalso(Region.SA_EAST_1, pedido -> {
            recebido[0] = pedido;
            return resposta("{\"itens\": []}", 10, 5);
        }), MODELO_BASE, null, null);

        leitor.ler(new PedidoAoModelo(InstrucaoDaLeitura.INSTRUCAO, InstrucaoDaLeitura.ESQUEMA_JSON,
                InstrucaoDaLeitura.TOKENS_DE_SAIDA, InstrucaoDaLeitura.pedidoDoTexto("Café 5,00"),
                null));

        assertThat(recebido[0].messages().getFirst().content()).singleElement()
                .satisfies(bloco -> assertThat(bloco.text()).contains("<<<\nCafé 5,00\n>>>"));
    }

    @Test
    @DisplayName("tempo esgotado e recusa do serviço viram falhas separadas")
    void falhas() {
        LeitorBedrock lento = new LeitorBedrock(new BedrockFalso(Region.SA_EAST_1, pedido -> {
            throw ApiCallTimeoutException.create(120_000);
        }), MODELO_BASE, null, null);
        LeitorBedrock recusado = new LeitorBedrock(new BedrockFalso(Region.SA_EAST_1, pedido -> {
            throw ThrottlingException.builder().message("Too many requests").build();
        }), MODELO_BASE, null, null);
        LeitorBedrock mudo = new LeitorBedrock(new BedrockFalso(Region.SA_EAST_1,
                pedido -> ConverseResponse.builder().output(ConverseOutput.fromMessage(
                        Message.builder().role(ConversationRole.ASSISTANT).content(List.of())
                                .build())).build()), MODELO_BASE, null, null);

        assertThatExceptionOfType(FalhaDoModelo.class).isThrownBy(() -> lento.ler(pedidoComFoto()))
                .satisfies(falha -> assertThat(falha.motivo()).isEqualTo(FalhaDoModelo.Motivo.TEMPO_ESGOTADO));
        assertThatExceptionOfType(FalhaDoModelo.class).isThrownBy(() -> recusado.ler(pedidoComFoto()))
                .satisfies(falha -> {
                    assertThat(falha.motivo()).isEqualTo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR);
                    assertThat(falha.getMessage()).contains("ThrottlingException")
                            .doesNotContain("Too many requests");
                });
        assertThatExceptionOfType(FalhaDoModelo.class).isThrownBy(() -> mudo.ler(pedidoComFoto()))
                .satisfies(falha -> assertThat(falha.motivo()).isEqualTo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR));
    }

    @Test
    @DisplayName("o custo sai do preço por milhão de tokens, e fica nulo sem preço")
    void custo() {
        BedrockFalso cliente = new BedrockFalso(Region.SA_EAST_1, pedido -> null);
        LeitorBedrock comPreco = new LeitorBedrock(cliente, MODELO_BASE, new BigDecimal("0.24"),
                new BigDecimal("0.24"));
        LeitorBedrock semPreco = new LeitorBedrock(cliente, MODELO_BASE, null, null);

        // 4 mil tokens de entrada e 1.500 de saída a 0,24 por milhão: 0,00132 dólar.
        assertThat(comPreco.custoEmDolar(4000, 1500)).isEqualByComparingTo("0.00132");
        assertThat(semPreco.custoEmDolar(4000, 1500)).isNull();
    }

    private static PedidoAoModelo pedidoComFoto() {
        return new PedidoAoModelo(InstrucaoDaLeitura.INSTRUCAO, InstrucaoDaLeitura.ESQUEMA_JSON,
                InstrucaoDaLeitura.TOKENS_DE_SAIDA, InstrucaoDaLeitura.PEDIDO_DA_FOTO, JPEG);
    }

    private static ConverseResponse resposta(String texto, int entrada, int saida) {
        return ConverseResponse.builder()
                .output(ConverseOutput.fromMessage(Message.builder().role(ConversationRole.ASSISTANT)
                        .content(ContentBlock.fromText(texto)).build()))
                .usage(TokenUsage.builder().inputTokens(entrada).outputTokens(saida)
                        .totalTokens(entrada + saida).build())
                .build();
    }

    /** O cliente do SDK sem rede: só a região e a conversa. */
    private record BedrockFalso(Region regiao, Function<ConverseRequest, ConverseResponse> conversa)
            implements BedrockRuntimeClient {

        @Override
        public BedrockRuntimeServiceClientConfiguration serviceClientConfiguration() {
            return BedrockRuntimeServiceClientConfiguration.builder().region(regiao).build();
        }

        @Override
        public ConverseResponse converse(ConverseRequest pedido) {
            return conversa.apply(pedido);
        }

        @Override
        public String serviceName() {
            return SERVICE_NAME;
        }

        @Override
        public void close() {
        }
    }
}
