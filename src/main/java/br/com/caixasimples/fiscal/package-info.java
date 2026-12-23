/**
 * Bounded Context fiscal: quem emite o documento e as tabelas oficiais que classificam o que se vende.
 *
 * <p><strong>Ainda não emite nota.</strong> Hoje tem o cadastro do emitente da Conta e as tabelas de
 * NCM e de classificação tributária do IBS e da CBS, com a importação delas. O certificado, o provedor
 * de emissão, o perfil fiscal do produto e o documento entram depois, e por isso nada daqui tem rota:
 * coletar o dado fiscal de um negócio antes de haver uso para ele seria coleta sem finalidade.
 *
 * <p>As duas tabelas são referência da plataforma, publicadas pelo governo e iguais para todo negócio,
 * sem a coluna da Conta. O emitente é dado da Conta, com o filtro de sempre.
 *
 * <p>Depende só de {@code shared}, e nenhum módulo depende dele.
 */
@ApplicationModule(displayName = "Fiscal")
package br.com.caixasimples.fiscal;

import org.springframework.modulith.ApplicationModule;
