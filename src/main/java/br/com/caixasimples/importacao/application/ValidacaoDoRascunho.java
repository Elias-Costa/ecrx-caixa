package br.com.caixasimples.importacao.application;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Confere o que o modelo escreveu e o transforma no rascunho que a tela revisa.
 *
 * <p><strong>As regras de campo são as do cadastro de Produto, copiadas aqui</strong>: o nome é
 * obrigatório e vai até 120 caracteres, a categoria e a unidade até 60, e o preço não é negativo, tem
 * até duas casas e até dez dígitos inteiros. A raiz do agregado Produto fica escondida dos outros
 * módulos, então a cópia é o caminho; um teste de contrato cria pelo cadastro de verdade os itens que
 * esta classe aceita e confere que ele recusa os que ela marca, para as duas não se afastarem.
 *
 * <p><strong>O item que fura uma regra não some</strong>: ele vem com a pendência, para o
 * administrador corrigir, porque um preço lido errado ainda é um item que existe no cardápio. Some só o
 * item sem nome, que não tem o que corrigir. O preço zero passa, como no cadastro, mas vem com aviso,
 * porque num cardápio quase sempre é preço que faltou.
 *
 * <p>O schema guia o modelo e não prova nada: o modelo local, em especial, pode escrever fora dele. Por
 * isso cada campo é lido com tolerância, e só a resposta sem a lista de itens é recusada inteira.
 */
public final class ValidacaoDoRascunho {

    static final int TAMANHO_DO_NOME = 120;
    static final int TAMANHO_DA_CATEGORIA = 60;
    static final int TAMANHO_DA_UNIDADE = 60;
    static final int DIGITOS_INTEIROS_DO_PRECO = 10;

    /**
     * O número do JSON lido como decimal exato, e não como ponto flutuante: 12.90 continua 12.90, e
     * nenhum preço ganha casas que o modelo não escreveu.
     */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private ValidacaoDoRascunho() {
    }

    /**
     * @param resposta o texto que o modelo devolveu
     * @return os itens na ordem de leitura, até {@link InstrucaoDaLeitura#MAXIMO_DE_ITENS}
     * @throws ForaDoSchemaException se a resposta não é um objeto com a lista de itens
     */
    public static Rascunho validar(String resposta) {
        JsonNode raiz;
        try {
            raiz = JSON.readTree(resposta == null ? "" : resposta);
        } catch (JacksonException ilegivel) {
            throw new ForaDoSchemaException("a resposta do modelo nao e JSON");
        }
        JsonNode lista = raiz == null ? null : raiz.get("itens");
        if (lista == null || !lista.isArray()) {
            throw new ForaDoSchemaException("a resposta do modelo nao tem a lista de itens");
        }

        int lidos = Math.min(lista.size(), InstrucaoDaLeitura.MAXIMO_DE_ITENS);
        List<ItemDoRascunho> itens = new ArrayList<>();
        for (int posicao = 0; posicao < lidos; posicao++) {
            ItemDoRascunho item = item(lista.get(posicao));
            if (item != null) {
                itens.add(item);
            }
        }
        // O modelo para em cem pelo schema; com cem lidos, a foto pode ter mais.
        boolean limiteAtingido = lista.size() >= InstrucaoDaLeitura.MAXIMO_DE_ITENS;
        return new Rascunho(List.copyOf(itens), limiteAtingido);
    }

    private static ItemDoRascunho item(JsonNode lido) {
        if (lido == null || !lido.isObject()) {
            return null;
        }
        String nome = texto(lido.get("nome"));
        if (nome == null) {
            return null;
        }
        List<String> pendencias = new ArrayList<>();
        List<String> avisos = new ArrayList<>();

        if (nome.length() > TAMANHO_DO_NOME) {
            pendencias.add(passouDoLimite("O nome", nome, TAMANHO_DO_NOME));
        }
        String categoria = texto(lido.get("categoria"));
        if (categoria != null && categoria.length() > TAMANHO_DA_CATEGORIA) {
            pendencias.add(passouDoLimite("A categoria", categoria, TAMANHO_DA_CATEGORIA));
        }
        String unidade = texto(lido.get("unidade"));
        if (unidade != null && unidade.length() > TAMANHO_DA_UNIDADE) {
            pendencias.add(passouDoLimite("A unidade", unidade, TAMANHO_DA_UNIDADE));
        }
        BigDecimal preco = preco(lido.get("preco"), pendencias, avisos);
        TipoDoItem tipo = tipo(lido.get("tipo"), avisos);

        return new ItemDoRascunho(nome, preco, unidade, categoria, tipo, List.copyOf(pendencias),
                List.copyOf(avisos));
    }

    /** O texto aparado, ou nulo quando falta, não é texto ou está em branco. */
    private static String texto(JsonNode campo) {
        if (campo == null || !campo.isString()) {
            return null;
        }
        String aparado = campo.stringValue().trim();
        return aparado.isEmpty() ? null : aparado;
    }

    private static String passouDoLimite(String campo, String texto, int limite) {
        return campo + " tem " + texto.length() + " caracteres; o limite é " + limite + ".";
    }

    /**
     * O preço como o cadastro o grava, com duas casas, ou nulo com a pendência quando ele não serve.
     * Nunca arredonda: um preço com três casas é leitura duvidosa, e quem decide o valor é o
     * administrador.
     */
    private static BigDecimal preco(JsonNode campo, List<String> pendencias, List<String> avisos) {
        if (campo == null || !campo.isNumber()) {
            pendencias.add("Sem preço legível. Informe o preço.");
            return null;
        }
        BigDecimal lido = campo.decimalValue().stripTrailingZeros();
        if (lido.scale() < 0) {
            lido = lido.setScale(0);
        }
        if (lido.signum() < 0) {
            pendencias.add("O preço lido é negativo. Informe o preço.");
            return null;
        }
        if (lido.scale() > 2) {
            pendencias.add("O preço lido tem mais de duas casas decimais. Informe o preço.");
            return null;
        }
        if (lido.precision() - lido.scale() > DIGITOS_INTEIROS_DO_PRECO) {
            pendencias.add("O preço lido é grande demais. Informe o preço.");
            return null;
        }
        BigDecimal preco = lido.setScale(2);
        if (preco.signum() == 0) {
            avisos.add("Preço zero. Confira se o item é cortesia ou se faltou o preço.");
        }
        return preco;
    }

    private static TipoDoItem tipo(JsonNode campo, List<String> avisos) {
        String lido = texto(campo);
        if ("SERVICO".equals(lido)) {
            return TipoDoItem.SERVICO;
        }
        if (!"PRODUTO".equals(lido)) {
            avisos.add("Confira se é produto ou serviço.");
        }
        return TipoDoItem.PRODUTO;
    }

    /**
     * O que a tela revisa.
     *
     * @param limiteAtingido verdadeiro quando o modelo chegou ao máximo de itens, e a foto ou o texto
     *                       pode ter mais
     */
    public record Rascunho(List<ItemDoRascunho> itens, boolean limiteAtingido) {
    }

    /**
     * Um item lido, como a tela o mostra.
     *
     * @param preco      com duas casas; nulo quando não foi lido ou furou uma regra
     * @param pendencias o que precisa ser corrigido antes de cadastrar, em texto de tela
     * @param avisos     o que pede conferência, sem impedir o cadastro
     */
    public record ItemDoRascunho(String nome, BigDecimal preco, String unidade, String categoria,
            TipoDoItem tipo, List<String> pendencias, List<String> avisos) {
    }

    /** Os dois tipos do cadastro, com os mesmos nomes, sem depender do módulo dele. */
    public enum TipoDoItem { PRODUTO, SERVICO }

    /** A resposta não tem a forma do schema; o diagnóstico vai ao log, nunca o conteúdo. */
    public static class ForaDoSchemaException extends RuntimeException {

        ForaDoSchemaException(String diagnostico) {
            super(diagnostico);
        }
    }
}
