/**
 * Leitura do pedido colado: o operador cola o pedido como chegou por mensagem, e um modelo de
 * linguagem diz quais itens do catálogo foram pedidos e em que quantidade, para a conferência que vira
 * comanda.
 *
 * <p><strong>O módulo só transforma texto em rascunho.</strong> Não cria venda: quem cria a comanda é
 * o aplicativo, depois da conferência, pelos gestos de sempre da venda, também sem rede. Não consulta o
 * cadastro: o aplicativo manda o nome e a unidade dos itens do catálogo, e o rascunho aponta para eles
 * pela posição na lista enviada, sem id de produto.
 *
 * <p><strong>Nada fica guardado</strong>: nem o texto, nem os itens lidos, nem quem pediu. O telefone e
 * o e-mail saem do texto antes do envio ao provedor, e o registro de uso da base de IA guarda só o
 * metadado da chamada.
 *
 * <p>Depende de {@code shared}, da API de contas, para recusar a Conta só leitura, e da API da base de
 * IA. Nenhum módulo depende dele.
 */
@ApplicationModule(displayName = "Pedidos")
package br.com.caixasimples.pedidos;

import org.springframework.modulith.ApplicationModule;
