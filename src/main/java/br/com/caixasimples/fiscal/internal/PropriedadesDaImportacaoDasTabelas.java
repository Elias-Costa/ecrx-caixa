package br.com.caixasimples.fiscal.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * O que a {@link ImportacaoDasTabelasDoMantenedor} lê, vindo de quem roda o comando.
 *
 * @param ncm           caminho do arquivo da tabela NCM; em branco, ela fica como está
 * @param classificacao caminho do arquivo da tabela de classificação tributária; em branco, ela fica
 *                      como está
 * @param gravar        sem ele, a importação só confere e conta
 */
@ConfigurationProperties(prefix = "ecrx-caixa.tabelas-fiscais")
record PropriedadesDaImportacaoDasTabelas(String ncm, String classificacao, boolean gravar) {
}
