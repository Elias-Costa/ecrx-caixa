package br.com.caixasimples.ia.internal;

import br.com.caixasimples.ia.application.Recurso;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * O registro de uso do modelo, sempre sob o filtro da Conta do contexto: a contagem do teto de uma
 * Conta nunca enxerga os envios de outra (RNF05).
 */
public interface UsoDoModeloRepository extends JpaRepository<UsoDoModelo, UUID> {

    /**
     * Quantos envios do recurso a Conta já fez neste dia do balcão, com qualquer resultado ou ainda sem
     * ele.
     */
    long countByRecursoAndDia(Recurso recurso, LocalDate dia);

    List<UsoDoModelo> findByDiaOrderByOrdemNoDia(LocalDate dia);

    List<UsoDoModelo> findByRecursoAndDiaOrderByOrdemNoDia(Recurso recurso, LocalDate dia);
}
