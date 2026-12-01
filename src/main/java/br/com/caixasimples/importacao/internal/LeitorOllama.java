package br.com.caixasimples.importacao.internal;

import br.com.caixasimples.importacao.application.ModeloDeLinguagem;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * O modelo local, pela API do Ollama na máquina do desenvolvimento. Nada sai da máquina: serve para
 * montar a instrução, a tela e o eval sem custo e sem dado fora dela. A máquina do servidor publicado
 * não roda modelo de imagem, então este adaptador não chega à produção.
 *
 * <p>Uma chamada ao endpoint de conversa, sem streaming, com o schema da saída no campo de formato e a
 * foto em base64. Temperatura zero, para a mesma entrada dar a mesma leitura e o eval comparar modelos,
 * e não sorteios.
 *
 * <p>O tempo de espera vem do cliente HTTP que a configuração monta; esgotado, a falha diz isso, para o
 * registro de uso separar a lentidão do erro.
 */
class LeitorOllama implements ModeloDeLinguagem {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private final RestClient http;
    private final String modelo;

    /**
     * @param http   o cliente já apontado para o Ollama, com os tempos de espera
     * @param modelo o nome do modelo no Ollama, como {@code ministral-3:3b}
     */
    LeitorOllama(RestClient http, String modelo) {
        this.http = Objects.requireNonNull(http, "cliente http nao pode ser nulo");
        if (modelo == null || modelo.isBlank()) {
            throw new IllegalArgumentException("o modelo do Ollama precisa ser informado");
        }
        this.modelo = modelo.trim();
    }

    @Override
    public boolean ligado() {
        return true;
    }

    @Override
    public String nome() {
        return "ollama:" + modelo;
    }

    /** O modelo local não cobra. */
    @Override
    public BigDecimal custoEmDolar(int tokensDeEntrada, int tokensDeSaida) {
        return BigDecimal.ZERO;
    }

    @Override
    public RespostaDoModelo ler(PedidoAoModelo pedido) {
        String corpo = JSON.writeValueAsString(corpoDoPedido(pedido));
        String resposta;
        try {
            resposta = http.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
                    .body(corpo).retrieve().body(String.class);
        } catch (ResourceAccessException semResposta) {
            if (tempoEsgotado(semResposta)) {
                throw new FalhaDoModelo(FalhaDoModelo.Motivo.TEMPO_ESGOTADO,
                        "o Ollama nao respondeu no tempo", semResposta);
            }
            throw new FalhaDoModelo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR,
                    "o Ollama nao respondeu: " + semResposta.getClass().getSimpleName(), semResposta);
        } catch (RestClientException recusa) {
            throw new FalhaDoModelo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR,
                    "o Ollama recusou o pedido: " + recusa.getClass().getSimpleName(), recusa);
        }
        return lerResposta(resposta);
    }

    /** O pedido como a API do Ollama o recebe. */
    Map<String, Object> corpoDoPedido(PedidoAoModelo pedido) {
        Map<String, Object> usuario = new LinkedHashMap<>();
        usuario.put("role", "user");
        usuario.put("content", pedido.mensagem());
        if (pedido.jpeg() != null) {
            usuario.put("images", List.of(Base64.getEncoder().encodeToString(pedido.jpeg())));
        }
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("model", modelo);
        corpo.put("stream", false);
        corpo.put("format", JSON.readTree(pedido.esquemaJson()));
        corpo.put("options", Map.of("temperature", 0, "num_predict", pedido.tokensDeSaida()));
        corpo.put("messages", List.of(Map.of("role", "system", "content", pedido.instrucao()), usuario));
        return corpo;
    }

    /**
     * O texto que o modelo escreveu e as contagens de tokens, que o Ollama chama de avaliação do prompt
     * e de avaliação.
     */
    private static RespostaDoModelo lerResposta(String resposta) {
        JsonNode raiz;
        try {
            raiz = JSON.readTree(resposta == null ? "" : resposta);
        } catch (JacksonException ilegivel) {
            throw new FalhaDoModelo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR,
                    "o Ollama respondeu algo que nao e JSON", ilegivel);
        }
        JsonNode conteudo = raiz == null ? null : raiz.path("message").get("content");
        if (conteudo == null || !conteudo.isString()) {
            throw new FalhaDoModelo(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR,
                    "o Ollama respondeu sem a mensagem do modelo", null);
        }
        return new RespostaDoModelo(conteudo.stringValue(), inteiro(raiz.get("prompt_eval_count")),
                inteiro(raiz.get("eval_count")));
    }

    private static Integer inteiro(JsonNode campo) {
        return campo != null && campo.isIntegralNumber() ? campo.intValue() : null;
    }

    private static boolean tempoEsgotado(Throwable falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof SocketTimeoutException || causa instanceof HttpTimeoutException) {
                return true;
            }
        }
        return false;
    }
}
