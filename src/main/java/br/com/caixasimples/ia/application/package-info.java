/**
 * A API da base de IA que os módulos de leitura enxergam: a porta do provedor, os recursos com o teto
 * de cada um, as funcionalidades e o serviço que reserva, chama e registra.
 *
 * <p>O Modulith expõe apenas o pacote-base de cada módulo, e a anotação abaixo expõe também este. O
 * {@code internal} continua oculto: a entidade do registro de uso e o repositório dela não saem do
 * módulo, e ninguém de fora grava ou apaga uma linha do teto.
 */
@NamedInterface("application")
package br.com.caixasimples.ia.application;

import org.springframework.modulith.NamedInterface;
