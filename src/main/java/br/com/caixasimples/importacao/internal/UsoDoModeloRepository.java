package br.com.caixasimples.importacao.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * O registro de uso do modelo, sempre sob o filtro da Conta do contexto: a contagem do teto de uma
 * Conta nunca enxerga os envios de outra (RNF05).
 */
public interface UsoDoModeloRepository extends JpaRepository<UsoDoModelo, UUID> {

    /** Quantos envios a Conta já fez neste dia do balcão, com qualquer resultado ou ainda sem ele. */
    long countByDia(LocalDate dia);

    List<UsoDoModelo> findByDiaOrderByOrdemNoDia(LocalDate dia);
}
