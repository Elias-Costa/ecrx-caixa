package br.com.caixasimples.ia.application;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A porta do provedor do modelo de linguagem. Há uma implementação por provedor, o modelo local no
 * desenvolvimento e o Bedrock em São Paulo, e a suíte de testes usa uma falsa: trocar de provedor ou
 * de biblioteca reescreve o adaptador, não o recurso.
 *
 * <p><strong>O adaptador não decide nada</strong> além de como falar com o provedor. A instrução, o
 * schema da saída e o limite de tokens chegam prontos no pedido, iguais para todos, e a resposta volta
 * como o texto que o modelo escreveu, sem leitura: quem confere o schema e as regras é o módulo que
 * pediu a leitura, com as regras dele. Assim o eval, que compara provedores, mede o modelo e não o
 * adaptador.
 */
public interface ModeloDeLinguagem {

    /**
     * Se há provedor configurado. Desligado, cada leitura responde que o recurso não está disponível,
     * sem gastar envio.
     */
    boolean ligado();

    /** Provedor e modelo, como o registro de uso os guarda: {@code ollama:ministral-3:3b}. */
    String nome();

    /**
     * O custo de uma chamada em dólar, pelo preço configurado na época; nulo sem preço configurado.
     */
    BigDecimal custoEmDolar(int tokensDeEntrada, int tokensDeSaida);

    /**
     * Uma chamada ao provedor, sem streaming.
     *
     * @throws FalhaDoModelo se o provedor não respondeu no tempo, recusou o pedido ou devolveu algo
     *                       que não é a resposta esperada
     */
    RespostaDoModelo ler(PedidoAoModelo pedido);

    /**
     * O que vai ao modelo: a instrução, o schema da saída, o máximo de tokens de saída, a mensagem do
     * usuário e, quando a entrada é foto, a foto.
     *
     * @param mensagem o pedido da foto, ou o texto colado já entre as marcas de começo e fim, com o que
     *                 mais a leitura precisar antes dele
     * @param jpeg     a foto em JPEG; nula quando a entrada é texto
     */
    record PedidoAoModelo(String instrucao, String esquemaJson, int tokensDeSaida, String mensagem,
            byte[] jpeg) {

        public PedidoAoModelo {
            Objects.requireNonNull(instrucao, "instrucao nao pode ser nula");
            Objects.requireNonNull(esquemaJson, "esquema nao pode ser nulo");
            Objects.requireNonNull(mensagem, "mensagem nao pode ser nula");
        }
    }

    /**
     * O que o modelo escreveu e quanto a chamada usou. Os tokens podem faltar quando o provedor não
     * os informa.
     */
    record RespostaDoModelo(String json, Integer tokensDeEntrada, Integer tokensDeSaida) {
    }

    /**
     * A chamada ao provedor falhou. A mensagem é diagnóstico para o log e nunca leva o conteúdo
     * enviado; o texto de tela sai de quem trata a falha.
     */
    class FalhaDoModelo extends RuntimeException {

        /** O que o registro de uso guarda da falha. */
        public enum Motivo { TEMPO_ESGOTADO, FALHA_DO_PROVEDOR }

        private final Motivo motivo;

        public FalhaDoModelo(Motivo motivo, String diagnostico, Throwable causa) {
            super(diagnostico, causa);
            this.motivo = Objects.requireNonNull(motivo, "motivo nao pode ser nulo");
        }

        public Motivo motivo() {
            return motivo;
        }
    }
}
