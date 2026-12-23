package br.com.caixasimples.fiscal.internal;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Sem filtro de Conta, porque a tabela é referência da plataforma. Só a importação escreve aqui. */
interface ClassificacaoTributariaRepository
        extends JpaRepository<ClassificacaoTributariaEntity, UUID> {
}
