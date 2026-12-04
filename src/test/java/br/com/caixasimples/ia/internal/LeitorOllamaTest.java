package br.com.caixasimples.ia.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import br.com.caixasimples.ia.application.ModeloDeLinguagem.FalhaDoModelo;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.PedidoAoModelo;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.RespostaDoModelo;
import br.com.caixasimples.importacao.application.InstrucaoDaLeitura;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** O adaptador do Ollama sem rede, com o servidor HTTP simulado. */
class LeitorOllamaTest {

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 7, 8, 9};

    private final RestClient.Builder construtor = RestClient.builder().baseUrl("http://ollama.test");
    private final MockRestServiceServer servidor = MockRestServiceServer.bindTo(construtor).build();
    private final LeitorOllama leitor = new LeitorOllama(construtor.build(), "ministral-3:3b");

    @Test
    @DisplayName("o pedido leva o modelo, o schema no formato, a foto em base64 e temperatura zero")
    void montaOPedidoELeARespostaComOsTokens() {
        JsonNode[] corpo = new JsonNode[1];
        servidor.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(pedido -> corpo[0] = JsonMapper.builder().build()
                        .readTree(((MockClientHttpRequest) pedido).getBodyAsString()))
                .andRespond(withSuccess("""
                        {"model": "ministral-3:3b", "message": {"role": "assistant",
                         "content": "{\\"itens\\": []}"}, "done": true,
                         "prompt_eval_count": 2900, "eval_count": 15}""", MediaType.APPLICATION_JSON));

        RespostaDoModelo resposta = leitor.ler(new PedidoAoModelo(InstrucaoDaLeitura.INSTRUCAO,
                InstrucaoDaLeitura.ESQUEMA_JSON, InstrucaoDaLeitura.TOKENS_DE_SAIDA,
                InstrucaoDaLeitura.PEDIDO_DA_FOTO, JPEG));

        servidor.verify();
        assertThat(resposta).isEqualTo(new RespostaDoModelo("{\"itens\": []}", 2900, 15));
        JsonNode enviado = corpo[0];
        assertThat(enviado.path("model").asString()).isEqualTo("ministral-3:3b");
        assertThat(enviado.path("stream").asBoolean()).isFalse();
        assertThat(enviado.path("format").path("properties").path("itens").path("maxItems").asInt())
                .isEqualTo(100);
        assertThat(enviado.path("options").path("temperature").asInt()).isZero();
        assertThat(enviado.path("options").path("num_ctx").asInt())
                .as("a instrução, o schema, a foto e os oito mil tokens de saída cabem")
                .isEqualTo(12_288);
        assertThat(enviado.path("messages").get(0).path("role").asString()).isEqualTo("system");
        assertThat(enviado.path("messages").get(0).path("content").asString())
                .isEqualTo(InstrucaoDaLeitura.INSTRUCAO);
        JsonNode usuario = enviado.path("messages").get(1);
        assertThat(usuario.path("content").asString()).isEqualTo(InstrucaoDaLeitura.PEDIDO_DA_FOTO);
        assertThat(usuario.path("images").get(0).asString())
                .isEqualTo(Base64.getEncoder().encodeToString(JPEG));
    }

    @Test
    @DisplayName("o texto vai sem imagens")
    void textoSemImagens() {
        JsonNode[] corpo = new JsonNode[1];
        servidor.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(pedido -> corpo[0] = JsonMapper.builder().build()
                        .readTree(((MockClientHttpRequest) pedido).getBodyAsString()))
                .andRespond(withSuccess("{\"message\": {\"content\": \"{}\"}}",
                        MediaType.APPLICATION_JSON));

        RespostaDoModelo resposta = leitor.ler(new PedidoAoModelo(InstrucaoDaLeitura.INSTRUCAO,
                InstrucaoDaLeitura.ESQUEMA_JSON, InstrucaoDaLeitura.TOKENS_DE_SAIDA,
                InstrucaoDaLeitura.pedidoDoTexto("Pão 1,00"), null));

        assertThat(corpo[0].path("messages").get(1).has("images")).isFalse();
        assertThat(resposta.tokensDeEntrada()).as("sem contagem na resposta").isNull();
    }

    @Test
    @DisplayName("tempo esgotado, erro do servidor e resposta sem mensagem viram falhas separadas")
    void falhas() {
        servidor.expect(requestTo("http://ollama.test/api/chat"))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));
        assertThatExceptionOfType(FalhaDoModelo.class).isThrownBy(() -> leitor.ler(pedidoDeTexto()))
                .satisfies(falha -> assertThat(falha.motivo())
                        .isEqualTo(FalhaDoModelo.Motivo.TEMPO_ESGOTADO));

        servidor.reset();
        servidor.expect(requestTo("http://ollama.test/api/chat")).andRespond(withServerError());
        assertThatExceptionOfType(FalhaDoModelo.class).isThrownBy(() -> leitor.ler(pedidoDeTexto()))
                .satisfies(falha -> assertThat(falha.motivo())
                        .isEqualTo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR));

        servidor.reset();
        servidor.expect(requestTo("http://ollama.test/api/chat"))
                .andRespond(withSuccess("{\"error\": \"model not found\"}", MediaType.APPLICATION_JSON));
        assertThatExceptionOfType(FalhaDoModelo.class).isThrownBy(() -> leitor.ler(pedidoDeTexto()))
                .satisfies(falha -> assertThat(falha.motivo())
                        .isEqualTo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR));
    }

    @Test
    @DisplayName("o modelo local custa zero e se nomeia pelo provedor e pelo modelo")
    void nomeECusto() {
        assertThat(leitor.nome()).isEqualTo("ollama:ministral-3:3b");
        assertThat(leitor.custoEmDolar(4000, 1500)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    private static PedidoAoModelo pedidoDeTexto() {
        return new PedidoAoModelo(InstrucaoDaLeitura.INSTRUCAO, InstrucaoDaLeitura.ESQUEMA_JSON,
                InstrucaoDaLeitura.TOKENS_DE_SAIDA, InstrucaoDaLeitura.pedidoDoTexto("Pão 1,00"), null);
    }

    @Test
    @DisplayName("o contexto pedido cobre a entrada e a saída, em degraus de 4.096 tokens")
    void contextoCobreEntradaESaida() {
        PedidoAoModelo curto = new PedidoAoModelo("i".repeat(2_000), "{}", 1_000, "m".repeat(2_000), null);
        PedidoAoModelo longo = new PedidoAoModelo("i".repeat(2_000), "{}", 4_000, "m".repeat(10_000), null);

        assertThat(LeitorOllama.contextoNecessario(curto)).isEqualTo(4_096);
        assertThat(LeitorOllama.contextoNecessario(longo)).isEqualTo(12_288);
    }
}
