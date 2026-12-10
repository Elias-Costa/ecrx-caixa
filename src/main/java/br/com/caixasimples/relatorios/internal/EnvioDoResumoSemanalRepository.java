package br.com.caixasimples.relatorios.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/**
 * Quem já recebeu o resumo de cada semana, sempre sob o filtro da Conta do contexto (RNF05).
 *
 * <p>Herda de {@link Repository}, o marcador do Spring Data, e declara só o que se usa: gravar e
 * perguntar por uma semana. A linha não se altera nem se apaga por aqui, e a assinatura diz isso.
 */
interface EnvioDoResumoSemanalRepository extends Repository<EnvioDoResumoSemanal, UUID> {

    EnvioDoResumoSemanal save(EnvioDoResumoSemanal envio);

    /** @param semana a segunda-feira em que ela começa */
    List<EnvioDoResumoSemanal> findBySemana(LocalDate semana);
}
