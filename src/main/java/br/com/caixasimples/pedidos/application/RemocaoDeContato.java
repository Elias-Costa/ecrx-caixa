package br.com.caixasimples.pedidos.application;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tira do texto do pedido o telefone e o e-mail antes de ele ir ao provedor. O pedido copiado do
 * aplicativo de mensagens traz o número de quem pediu no cabeçalho de cada mensagem, e o item não
 * depende dele.
 *
 * <p><strong>Por regra, e não pelo modelo</strong>: o que já chegou ao provedor não volta. A regra é
 * larga de propósito: o telefone é uma sequência de dígitos, espaços, pontos, hífens e parênteses, com
 * mais na frente se houver, que soma oito dígitos ou mais. Pega também o CEP e o CPF, que o item também
 * não usa. O preço escrito com vírgula, a quantidade e a data, com a barra, não chegam a oito dígitos
 * seguidos nessa forma e ficam como estão.
 *
 * <p>O nome e o endereço por extenso não têm forma que uma regra reconheça sem levar junto o nome do
 * item; a instrução manda o modelo ignorá-los, e nada do que ele lê fica guardado.
 */
public final class RemocaoDeContato {

    static final String NO_LUGAR_DO_EMAIL = "[e-mail]";
    static final String NO_LUGAR_DO_TELEFONE = "[telefone]";

    /** Oito dígitos é o menor telefone fixo sem o código de área. */
    static final int DIGITOS_DO_TELEFONE = 8;

    private static final Pattern EMAIL =
            Pattern.compile("[\\p{L}0-9._%+\\-]+@[\\p{L}0-9.\\-]+\\.[\\p{L}]{2,}");

    /**
     * Começa e termina num dígito, com o parêntese de abertura e o sinal de mais opcionais na frente.
     * O espaço é só o da linha, inclusive o espaço fixo que o aplicativo de mensagens às vezes copia:
     * a quebra de linha separa dois números, como a quantidade de uma linha e a da seguinte.
     */
    private static final Pattern CANDIDATO_A_TELEFONE =
            Pattern.compile("\\+?\\(?\\d[\\d\\h.()\\-]*\\d");

    private RemocaoDeContato() {
    }

    /** O texto com cada e-mail e cada telefone trocado pela marca. */
    public static String remover(String texto) {
        String semEmail = EMAIL.matcher(texto).replaceAll(Matcher.quoteReplacement(NO_LUGAR_DO_EMAIL));
        Matcher candidato = CANDIDATO_A_TELEFONE.matcher(semEmail);
        StringBuilder limpo = new StringBuilder();
        while (candidato.find()) {
            String trecho = candidato.group();
            String noLugar = digitos(trecho) >= DIGITOS_DO_TELEFONE ? NO_LUGAR_DO_TELEFONE : trecho;
            candidato.appendReplacement(limpo, Matcher.quoteReplacement(noLugar));
        }
        candidato.appendTail(limpo);
        return limpo.toString();
    }

    private static int digitos(String trecho) {
        int digitos = 0;
        for (int posicao = 0; posicao < trecho.length(); posicao++) {
            if (Character.isDigit(trecho.charAt(posicao))) {
                digitos++;
            }
        }
        return digitos;
    }
}
