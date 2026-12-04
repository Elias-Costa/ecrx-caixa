package br.com.caixasimples.ia.internal;

import br.com.caixasimples.ia.application.ModeloDeLinguagem;
import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;

/**
 * Escolhe o provedor do modelo pela variável de ambiente, e só por ela: em branco, os recursos de
 * leitura ficam desligados, que é o padrão e o caso do servidor publicado até o provedor de produção ser
 * escolhido; {@code ollama} liga o modelo local; {@code bedrock}, o Bedrock em São Paulo. Qualquer outro
 * valor impede a aplicação de subir, para um erro de digitação não virar recurso desligado em silêncio.
 *
 * <p><strong>Dois minutos de espera pelo provedor</strong>, nos dois: cobre a primeira chamada do
 * Bedrock com um schema novo, de uns noventa segundos, a foto no modelo local e o pedido com o catálogo
 * inteiro. O aplicativo espera um pouco mais, para a resposta da falha chegar antes do prazo dele.
 *
 * <p>Um provedor e um modelo servem a todos os recursos de leitura.
 *
 * <p>O cliente do Bedrock fica na região de São Paulo, fixa aqui, como os do S3 e do SES, e as
 * credenciais vêm do ambiente pela cadeia padrão do SDK, lidas só na primeira chamada.
 */
@Configuration(proxyBeanMethods = false)
class ConfiguracaoDoModelo {

    static final Duration ESPERA_PELO_PROVEDOR = Duration.ofSeconds(120);

    private static final Duration ESPERA_PELA_CONEXAO = Duration.ofSeconds(5);

    /** O modelo local quando nenhum é informado: cabe inteiro numa placa de vídeo de 6 GB. */
    static final String MODELO_LOCAL_PADRAO = "ministral-3:3b";

    @Bean
    ModeloDeLinguagem modeloDeLinguagem(
            @Value("${ecrx-caixa.ia.provedor:}") String provedor,
            @Value("${ecrx-caixa.ia.modelo:}") String modelo,
            @Value("${ecrx-caixa.ia.ollama-url:http://localhost:11434}") String urlDoOllama,
            @Value("${ecrx-caixa.ia.preco-entrada:}") String precoDeEntrada,
            @Value("${ecrx-caixa.ia.preco-saida:}") String precoDeSaida) {
        return switch (provedor.trim()) {
            case "" -> new ModeloDesligado();
            case "ollama" -> new LeitorOllama(clienteDoOllama(urlDoOllama),
                    modelo.isBlank() ? MODELO_LOCAL_PADRAO : modelo);
            case "bedrock" -> {
                if (modelo.isBlank()) {
                    throw new IllegalStateException("Com o provedor bedrock, informe o id do modelo base"
                            + " em ECRX_CAIXA_IA_MODELO.");
                }
                yield new LeitorBedrock(clienteDoBedrock(), modelo, preco(precoDeEntrada),
                        preco(precoDeSaida));
            }
            default -> throw new IllegalStateException("ECRX_CAIXA_IA_PROVEDOR aceita ollama,"
                    + " bedrock ou nada, que desliga a leitura. Recebido: " + provedor);
        };
    }

    static RestClient clienteDoOllama(String urlDoOllama) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(ESPERA_PELA_CONEXAO);
        fabrica.setReadTimeout(ESPERA_PELO_PROVEDOR);
        return RestClient.builder().baseUrl(urlDoOllama).requestFactory(fabrica).build();
    }

    static BedrockRuntimeClient clienteDoBedrock() {
        return BedrockRuntimeClient.builder()
                .region(Region.SA_EAST_1)
                .overrideConfiguration(configuracao ->
                        configuracao.apiCallTimeout(ESPERA_PELO_PROVEDOR))
                .build();
    }

    /** Dólar por milhão de tokens, com ponto decimal; em branco, sem preço. */
    static BigDecimal preco(String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        BigDecimal preco = new BigDecimal(valor.trim());
        if (preco.signum() < 0) {
            throw new IllegalStateException("O preço por milhão de tokens não pode ser negativo: "
                    + valor);
        }
        return preco;
    }

    /**
     * Sem provedor: as telas não mostram o botão da leitura, e as rotas respondem que o recurso não
     * está disponível.
     */
    static final class ModeloDesligado implements ModeloDeLinguagem {

        @Override
        public boolean ligado() {
            return false;
        }

        @Override
        public String nome() {
            return "desligado";
        }

        @Override
        public BigDecimal custoEmDolar(int tokensDeEntrada, int tokensDeSaida) {
            return null;
        }

        @Override
        public RespostaDoModelo ler(PedidoAoModelo pedido) {
            throw new IllegalStateException("o recurso esta desligado e nao chama provedor nenhum");
        }
    }
}
