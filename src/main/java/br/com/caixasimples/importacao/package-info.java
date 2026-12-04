/**
 * Importação do catálogo por foto ou texto: o administrador fotografa o cardápio ou o quadro de
 * preços, ou cola a lista que já tem, e um modelo de linguagem devolve um rascunho de produtos para
 * ele revisar.
 *
 * <p><strong>O módulo só transforma foto ou texto em rascunho.</strong> Não grava produto: quem grava
 * é o aplicativo, depois da revisão, pelo cadastro de sempre, com as regras de sempre, também sem rede.
 * Não guarda a foto nem o texto, nem no banco, nem em arquivo, nem no log. O cadastro não conhece este
 * módulo, e este não depende do cadastro: o núcleo do balcão não ganha fornecedor externo.
 *
 * <p>A chamada ao modelo, o registro de uso e o teto de envios por dia do catálogo ficam na base de
 * IA, que a leitura do pedido também usa; aqui ficam a instrução, a conferência do rascunho e o texto de
 * cada recusa.
 *
 * <p>Depende de {@code shared}, da API de contas, para recusar a Conta só leitura, e da API da base de
 * IA. Nenhum módulo depende dele.
 */
@ApplicationModule(displayName = "Importacao")
package br.com.caixasimples.importacao;

import org.springframework.modulith.ApplicationModule;
