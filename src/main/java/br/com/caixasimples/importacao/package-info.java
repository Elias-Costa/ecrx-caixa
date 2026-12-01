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
 * <p><strong>A base de IA mora aqui</strong> enquanto este for o único uso dela: a porta do provedor,
 * com um adaptador para o modelo local e outro para o Bedrock em São Paulo, o registro de uso por
 * Conta, sem conteúdo, e o teto de envios por dia. Uma abstração se justifica com dois usos reais;
 * quando o segundo chegar, a base sai para um módulo próprio.
 *
 * <p>Depende de {@code shared} e da API de contas, para recusar a Conta só leitura. Nenhum módulo
 * depende dele.
 */
@ApplicationModule(displayName = "Importacao")
package br.com.caixasimples.importacao;

import org.springframework.modulith.ApplicationModule;
