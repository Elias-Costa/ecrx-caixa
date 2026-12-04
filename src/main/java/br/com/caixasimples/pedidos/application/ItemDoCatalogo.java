package br.com.caixasimples.pedidos.application;

/**
 * Um item do catálogo como o aplicativo o manda para a leitura: só o nome e a unidade de venda. O id e
 * o preço ficam no aparelho, que volta ao produto pela posição do item na lista.
 *
 * @param unidade a unidade do cadastro, como kg ou un; nula quando o produto não tem
 */
public record ItemDoCatalogo(String nome, String unidade) {
}
