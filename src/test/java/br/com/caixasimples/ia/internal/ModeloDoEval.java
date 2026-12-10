package br.com.caixasimples.ia.internal;

import br.com.caixasimples.ia.application.ModeloDeLinguagem;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.FalhaDoModelo;

/**
 * O alvo dos evals, montado com os mesmos adaptadores e os mesmos clientes da aplicação, pelas
 * propriedades do comando: {@code eval.alvo} ({@code ollama} ou {@code bedrock}), {@code eval.modelo},
 * {@code eval.ollama-url}, {@code eval.preco-entrada} e {@code eval.preco-saida}. Os adaptadores são do
 * pacote; os evals de cada leitura moram no pacote dela e chegam a eles por aqui.
 */
public final class ModeloDoEval {

    private ModeloDoEval() {
    }

    public static ModeloDeLinguagem pelasPropriedades() {
        String alvo = System.getProperty("eval.alvo", "");
        String modelo = System.getProperty("eval.modelo", "");
        return switch (alvo) {
            case "ollama" -> new LeitorOllama(ConfiguracaoDoModelo.clienteDoOllama(
                    System.getProperty("eval.ollama-url", "http://localhost:11434")),
                    modelo.isBlank() ? ConfiguracaoDoModelo.MODELO_LOCAL_PADRAO : modelo);
            case "bedrock" -> new LeitorBedrock(ConfiguracaoDoModelo.clienteDoBedrock(), modelo,
                    ConfiguracaoDoModelo.preco(System.getProperty("eval.preco-entrada")),
                    ConfiguracaoDoModelo.preco(System.getProperty("eval.preco-saida")));
            default -> throw new IllegalStateException("eval.alvo aceita ollama ou bedrock: " + alvo);
        };
    }

    /**
     * Escreve no console por que o provedor recusou a leitura. O resultado guarda só o motivo, e a
     * aplicação não leva a mensagem do provedor ao log, porque ela pode repetir parte do pedido; aqui ela
     * é o único jeito de saber se a recusa foi do schema, da permissão, do modelo ou da retenção. Fica
     * fora do arquivo de resultado, que é público.
     */
    public static void relatarFalha(String entrada, FalhaDoModelo falha) {
        Throwable causa = falha.getCause();
        System.out.println("falha em " + entrada + ": " + falha.getMessage()
                + (causa == null ? "" : " | " + causa.getMessage()));
    }
}
