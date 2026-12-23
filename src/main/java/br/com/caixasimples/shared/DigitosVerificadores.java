package br.com.caixasimples.shared;

/**
 * A conferência dos dígitos verificadores do CPF e do CNPJ.
 *
 * <p>Mora aqui porque dois módulos conferem um CNPJ: a chave Pix da Conta e o cadastro do emitente
 * fiscal. Uma cópia em cada um deixaria o CNPJ alfanumérico valer num lugar e ser recusado no outro no
 * dia em que só uma delas fosse corrigida.
 *
 * <p>Só confere a conta. O formato, com ou sem pontuação, e a mensagem de recusa são de quem chama, que
 * sabe o nome do campo na tela.
 */
public final class DigitosVerificadores {

    private static final int BASE_DO_CPF = 9;
    private static final int BASE_DO_CNPJ = 12;

    private DigitosVerificadores() {
    }

    /**
     * Se os dois últimos dígitos do CPF são os que os nove primeiros pedem.
     *
     * @param cpf os onze dígitos, sem pontuação
     */
    public static boolean conferemNoCpf(String cpf) {
        return !todosIguais(cpf) && conferem(cpf, BASE_DO_CPF, 11);
    }

    /**
     * Se os dois últimos dígitos do CNPJ são os que os doze primeiros caracteres pedem.
     *
     * @param cnpj os catorze caracteres, sem pontuação e com as letras em maiúsculas
     */
    public static boolean conferemNoCnpj(String cnpj) {
        return !todosIguais(cnpj) && conferem(cnpj, BASE_DO_CNPJ, 9);
    }

    /** Um dígito só repetido passa na conta, e não é documento de ninguém. */
    private static boolean todosIguais(String texto) {
        return texto.chars().allMatch(caractere -> caractere == texto.charAt(0));
    }

    /**
     * O CPF e o CNPJ seguem a mesma conta: os pesos crescem de 2 em diante, da direita para a esquerda,
     * voltando a 2 depois de 9 no CNPJ, e o resto da soma por 11 decide o dígito. Cada caractere vale o
     * código dele menos o do zero, o que dá aos algarismos o próprio valor e às letras do CNPJ
     * alfanumérico os valores de 17 a 42.
     *
     * @param base quantos caracteres vêm antes dos dígitos verificadores
     */
    private static boolean conferem(String texto, int base, int pesoMaximo) {
        for (int posicao = base; posicao < base + 2; posicao++) {
            int soma = 0;
            int peso = 2;
            for (int i = posicao - 1; i >= 0; i--) {
                soma += (texto.charAt(i) - '0') * peso;
                peso = peso == pesoMaximo ? 2 : peso + 1;
            }
            int resto = soma % 11;
            int esperado = resto < 2 ? 0 : 11 - resto;
            if (texto.charAt(posicao) - '0' != esperado) {
                return false;
            }
        }
        return true;
    }
}
