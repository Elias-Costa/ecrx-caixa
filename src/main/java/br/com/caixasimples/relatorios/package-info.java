/**
 * Bounded Context de relatórios: faturamento, itens mais vendidos e fluxo de caixa, com os
 * filtros por período, forma de pagamento e operador.
 *
 * <p><strong>Somente leitura sobre o dado dos outros.</strong> Este módulo nunca escreve em outro
 * módulo, e a restrição é verificada por {@code ModularityTests}. A única tabela que ele grava é a
 * dele: quem já recebeu o resumo de cada semana, para o e-mail não sair duas vezes.
 *
 * <p>Saem daqui também os dois resumos por e-mail, o de cada caixa fechado e o da semana, porque este
 * módulo já lê tudo o que eles contam e ninguém depende dele.
 *
 * <p>Todo relatório é do administrador, na tela e no e-mail.
 */
@ApplicationModule(displayName = "Relatorios")
package br.com.caixasimples.relatorios;

import org.springframework.modulith.ApplicationModule;
