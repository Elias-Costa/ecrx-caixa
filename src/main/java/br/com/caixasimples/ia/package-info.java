/**
 * A base de IA: a chamada ao modelo de linguagem que os recursos de leitura usam, o registro de uso de
 * cada chamada e o teto por dia de cada recurso, por Conta.
 *
 * <p><strong>Não lê nada por conta própria.</strong> Quem monta a instrução, o schema da saída e a
 * mensagem, e quem confere o que o modelo devolveu, é o módulo do recurso: a leitura do catálogo, na
 * importação, e a do pedido, em pedidos. Este módulo só chama o provedor, conta e registra.
 *
 * <p><strong>Sem framework de IA.</strong> A porta {@code ModeloDeLinguagem} tem um adaptador para o
 * modelo local do desenvolvimento e outro para o Bedrock em São Paulo, cada um com o cliente HTTP ou o
 * SDK do provedor. Trocar de provedor reescreve um adaptador, não os recursos.
 *
 * <p><strong>O registro de uso não guarda conteúdo</strong>: nem o que foi enviado, nem o que voltou,
 * nem quem pediu. Guarda o recurso, a funcionalidade, o modelo, a ordem do envio no dia, o resultado,
 * os tokens, o custo e o tempo.
 *
 * <p>Depende só de {@code shared}. A API para os outros módulos fica em {@code application}.
 */
@ApplicationModule(displayName = "IA")
package br.com.caixasimples.ia;

import org.springframework.modulith.ApplicationModule;
