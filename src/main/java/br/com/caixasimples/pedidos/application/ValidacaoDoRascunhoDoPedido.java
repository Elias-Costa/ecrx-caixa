package br.com.caixasimples.pedidos.application;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Confere o que o modelo escreveu e o transforma no rascunho que a conferência mostra.
 *
 * <p><strong>O número do item tem de estar na lista enviada.</strong> O que aponta para fora dela não
 * some: vira não achado, com o trecho, para o operador lançar pela busca, porque o cliente pediu alguma
 * coisa ali.
 *
 * <p><strong>As regras da quantidade são as do item da venda, copiadas aqui</strong>: maior que zero,
 * até três casas, abaixo de um bilhão e inteira no item vendido por un ou sem unidade, com as mesmas
 * frases. O agregado da venda fica escondido dos outros módulos, então a cópia é o caminho; um teste de
 * contrato lança pela rota da venda as quantidades que esta classe aceita e confere que ela recusa as que
 * esta marca, para as duas não se afastarem. A quantidade que fura uma regra vem vazia, com a pendência,
 * para o operador informar antes de criar a comanda; nunca é arredondada.
 *
 * <p><strong>O trecho é conferido contra o pedido, contra o nome do item e contra o tamanho dele</strong>,
 * pela {@link ConferenciaDoTrecho}: o que não passa leva aviso, e a tela traz o item desmarcado. O aviso não
 * é pendência; a quantidade e as pendências do item não mudam por ele.
 *
 * <p>O schema guia o modelo e não prova nada: o modelo local, em especial, pode escrever fora dele. Por
 * isso cada campo é lido com tolerância, e só a resposta sem a lista de itens é recusada inteira.
 */
public final class ValidacaoDoRascunhoDoPedido {

    static final int CASAS_DA_QUANTIDADE = 3;
    static final BigDecimal QUANTIDADE_ACIMA_DO_LIMITE = new BigDecimal("1000000000");
    static final String UNIDADE_INTEIRA = "un";

    /**
     * O número do JSON lido como decimal exato, e não como ponto flutuante: 0.3 continua 0.3, e nenhuma
     * quantidade ganha casas que o modelo não escreveu.
     */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private ValidacaoDoRascunhoDoPedido() {
    }

    /**
     * @param resposta o texto que o modelo devolveu
     * @param catalogo a lista que foi ao modelo, na mesma ordem
     * @param pedido   o texto do pedido como foi ao modelo, já sem o telefone e o e-mail
     * @return os itens e os não achados na ordem do pedido, até
     *         {@link InstrucaoDoPedido#MAXIMO_POR_LISTA} de cada lista do modelo
     * @throws ForaDoSchemaException se a resposta não é um objeto com a lista de itens
     */
    public static RascunhoDoPedido validar(String resposta, List<ItemDoCatalogo> catalogo,
            String pedido) {
        JsonNode raiz;
        try {
            raiz = JSON.readTree(resposta == null ? "" : resposta);
        } catch (JacksonException ilegivel) {
            throw new ForaDoSchemaException("a resposta do modelo nao e JSON");
        }
        JsonNode itensLidos = raiz == null ? null : raiz.get("itens");
        if (itensLidos == null || !itensLidos.isArray()) {
            throw new ForaDoSchemaException("a resposta do modelo nao tem a lista de itens");
        }
        JsonNode naoAchadosLidos = raiz.get("naoAchados");
        int quantosNaoAchados = naoAchadosLidos != null && naoAchadosLidos.isArray()
                ? naoAchadosLidos.size() : 0;

        ConferenciaDoTrecho conferencia = ConferenciaDoTrecho.doPedido(pedido);
        List<ItemDoPedido> itens = new ArrayList<>();
        List<NaoAchado> naoAchados = new ArrayList<>();
        for (int indice = 0; indice < Math.min(itensLidos.size(), InstrucaoDoPedido.MAXIMO_POR_LISTA);
                indice++) {
            JsonNode lido = itensLidos.get(indice);
            if (lido == null || !lido.isObject()) {
                continue;
            }
            String trecho = texto(lido.get("trecho"));
            Integer posicao = posicao(lido.get("item"), catalogo.size());
            if (posicao == null) {
                if (trecho != null) {
                    naoAchados.add(new NaoAchado(trecho));
                }
                continue;
            }
            itens.add(item(posicao, catalogo.get(posicao - 1), lido.get("quantidade"), trecho,
                    conferencia));
        }
        for (int indice = 0; indice < Math.min(quantosNaoAchados, InstrucaoDoPedido.MAXIMO_POR_LISTA);
                indice++) {
            JsonNode lido = naoAchadosLidos.get(indice);
            String trecho = lido == null || !lido.isObject() ? null : texto(lido.get("trecho"));
            if (trecho != null) {
                naoAchados.add(new NaoAchado(trecho));
            }
        }
        // O modelo para em cinquenta pelo schema; com cinquenta numa lista, o pedido pode ter mais.
        boolean limiteAtingido = itensLidos.size() >= InstrucaoDoPedido.MAXIMO_POR_LISTA
                || quantosNaoAchados >= InstrucaoDoPedido.MAXIMO_POR_LISTA;
        return new RascunhoDoPedido(List.copyOf(itens), List.copyOf(naoAchados), limiteAtingido);
    }

    /** A posição de 1 ao tamanho do catálogo, ou nula quando o número falta ou está fora da lista. */
    private static Integer posicao(JsonNode campo, int tamanhoDoCatalogo) {
        if (campo == null || !campo.isNumber()) {
            return null;
        }
        BigDecimal numero = campo.decimalValue();
        if (numero.signum() <= 0 || numero.stripTrailingZeros().scale() > 0
                || numero.compareTo(BigDecimal.valueOf(tamanhoDoCatalogo)) > 0) {
            return null;
        }
        return numero.intValueExact();
    }

    private static ItemDoPedido item(int posicao, ItemDoCatalogo doCatalogo, JsonNode campo,
            String trecho, ConferenciaDoTrecho conferencia) {
        List<String> pendencias = new ArrayList<>();
        BigDecimal quantidade = quantidade(doCatalogo, campo, pendencias);
        String lido = trecho == null ? "" : trecho;
        return new ItemDoPedido(posicao, quantidade, lido, List.copyOf(pendencias),
                conferencia.avisos(lido, doCatalogo.nome()));
    }

    /**
     * A quantidade como a venda a grava, ou nula com a pendência quando ela não serve. As frases são as
     * da venda, que a tela já mostra quando a quantidade digitada não serve.
     */
    private static BigDecimal quantidade(ItemDoCatalogo doCatalogo, JsonNode campo,
            List<String> pendencias) {
        if (campo == null || !campo.isNumber()) {
            pendencias.add("Informe a quantidade.");
            return null;
        }
        BigDecimal lida = campo.decimalValue().stripTrailingZeros();
        if (lida.scale() < 0) {
            lida = lida.setScale(0);
        }
        if (lida.signum() <= 0) {
            pendencias.add("Informe uma quantidade maior que zero.");
            return null;
        }
        if (lida.scale() > CASAS_DA_QUANTIDADE) {
            pendencias.add("Informe uma quantidade com até três casas decimais.");
            return null;
        }
        if (lida.compareTo(QUANTIDADE_ACIMA_DO_LIMITE) >= 0) {
            pendencias.add("Informe uma quantidade menor que um bilhão.");
            return null;
        }
        String unidade = doCatalogo.unidade() == null ? "" : doCatalogo.unidade().trim();
        boolean vendidoPorPeca = unidade.isEmpty() || unidade.equalsIgnoreCase(UNIDADE_INTEIRA);
        if (vendidoPorPeca && lida.remainder(BigDecimal.ONE).signum() != 0) {
            pendencias.add("O produto " + doCatalogo.nome().trim()
                    + " é vendido por unidade e só aceita quantidade inteira.");
            return null;
        }
        return lida;
    }

    /** O texto aparado, ou nulo quando falta, não é texto ou está em branco. */
    private static String texto(JsonNode campo) {
        if (campo == null || !campo.isString()) {
            return null;
        }
        String aparado = campo.stringValue().trim();
        return aparado.isEmpty() ? null : aparado;
    }

    /**
     * O que a conferência mostra.
     *
     * @param limiteAtingido verdadeiro quando o modelo chegou ao máximo de uma das listas, e o pedido
     *                       pode ter mais
     */
    public record RascunhoDoPedido(List<ItemDoPedido> itens, List<NaoAchado> naoAchados,
            boolean limiteAtingido) {
    }

    /**
     * Um item do catálogo que o pedido trouxe.
     *
     * @param posicao    de 1 ao tamanho do catálogo enviado, na ordem em que foi enviado
     * @param quantidade na unidade do item; nula quando o modelo não a converteu ou ela furou uma regra
     * @param trecho     as palavras do pedido que deram o item, para o operador conferir
     * @param pendencias o que precisa ser informado antes de criar a comanda, em texto de tela
     * @param avisos     por que o trecho não confirma o item, em texto de tela; o item com aviso vem
     *                   desmarcado na conferência, mas se inclui sem corrigir nada
     */
    public record ItemDoPedido(int posicao, BigDecimal quantidade, String trecho,
            List<String> pendencias, List<String> avisos) {
    }

    /** O que o pedido traz e o catálogo enviado não tem, com as palavras do pedido. */
    public record NaoAchado(String trecho) {
    }

    /** A resposta não tem a forma do schema; o diagnóstico vai ao log, nunca o conteúdo. */
    public static class ForaDoSchemaException extends RuntimeException {

        ForaDoSchemaException(String diagnostico) {
            super(diagnostico);
        }
    }
}
