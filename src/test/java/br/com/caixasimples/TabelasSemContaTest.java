package br.com.caixasimples;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A lista das tabelas que não têm a coluna da Conta (RNF05).
 *
 * <p>O filtro de isolamento depende da coluna, e uma tabela criada sem ela guardaria os dados de todos os
 * negócios juntos sem nada acusar. Aqui a tabela nova sem a coluna derruba a suíte até alguém escrever
 * nesta lista por que ela pode ficar sem.
 */
class TabelasSemContaTest extends TesteDeIntegracao {

    @Autowired JdbcTemplate banco;

    @Test
    @DisplayName("só a Conta, a referência da plataforma e as tabelas dos frameworks ficam sem a coluna da Conta")
    void soAsPrevistas() {
        List<String> semAColuna = banco.queryForList("""
                SELECT t.table_name FROM information_schema.tables t
                WHERE t.table_schema = 'public' AND t.table_type = 'BASE TABLE'
                  AND NOT EXISTS (SELECT 1 FROM information_schema.columns c
                      WHERE c.table_schema = t.table_schema AND c.table_name = t.table_name
                        AND c.column_name = 'conta_id')
                """, String.class);

        assertThat(semAColuna).containsExactlyInAnyOrder(
                // O id dela é a própria Conta das outras tabelas.
                "conta",
                // Referência da plataforma: igual para todo negócio, e nenhuma Conta a escreve.
                "modelo_produto", "ncm", "classificacao_tributaria",
                // Dos frameworks: a Conta de um evento viaja dentro dele, e o histórico é do schema.
                "event_publication", "flyway_schema_history");
    }
}
