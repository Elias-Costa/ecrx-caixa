package br.com.caixasimples.contas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.tuple;

import br.com.caixasimples.TesteDeIntegracao;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A {@code V37}, que cria a escolha do resumo da semana, aplicada sobre um banco em que um
 * administrador já tinha desligado o resumo do caixa.
 *
 * <p>O banco da suíte já nasce na última versão, então a prova roda num banco à parte, no mesmo
 * contêiner: o Flyway o leva até a {@code V36}, o teste grava os usuários por SQL e o Flyway aplica a
 * {@code V37}.
 */
class MigracaoDoResumoSemanalTest extends TesteDeIntegracao {

    private static final UUID CONTA = UUID.randomUUID();

    @Autowired
    private PostgreSQLContainer postgres;

    @Autowired
    private JdbcClient jdbcDaSuite;

    @Test
    @DisplayName("a V37 liga o resumo da semana em quem recebia o do caixa e o deixa desligado em quem o tinha desligado")
    void copiaAEscolhaDoResumoDoCaixa() {
        String nome = "migracao_v37_" + UUID.randomUUID().toString().replace("-", "");
        jdbcDaSuite.sql("CREATE DATABASE " + nome).update();
        try {
            String url = "jdbc:postgresql://" + postgres.getHost() + ":"
                    + postgres.getMappedPort(5432) + "/" + nome;
            migrarAte(url, "36");
            JdbcClient banco = JdbcClient.create(
                    new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword()));
            banco.sql("INSERT INTO conta (id, nome_negocio, plano, dia_de_vencimento,"
                            + " proximo_vencimento, em_teste)"
                            + " VALUES (:id, 'Loja da Esquina', 'COMPLETO', 5, '2026-12-05', false)")
                    .param("id", CONTA)
                    .update();
            UUID recebia = administrador(banco, true);
            UUID tinhaDesligado = administrador(banco, false);

            migrarAte(url, "37");

            assertThat(banco.sql("SELECT id, recebe_resumo, recebe_resumo_semanal FROM usuario")
                    .query((linha, n) -> tuple(linha.getObject("id", UUID.class),
                            linha.getBoolean("recebe_resumo"),
                            linha.getBoolean("recebe_resumo_semanal")))
                    .list())
                    .containsExactlyInAnyOrder(
                            tuple(recebia, true, true),
                            tuple(tinhaDesligado, false, false));

            // A semana é dita pela segunda-feira dela, e cada administrador tem uma linha por semana.
            registrarEnvio(banco, recebia, "2026-11-30");
            assertThatExceptionOfType(DataIntegrityViolationException.class)
                    .isThrownBy(() -> registrarEnvio(banco, recebia, "2026-11-30"))
                    .withMessageContaining("uq_envio_do_resumo_semanal");
            assertThatExceptionOfType(DataIntegrityViolationException.class)
                    .isThrownBy(() -> registrarEnvio(banco, recebia, "2026-12-01"))
                    .withMessageContaining("envio_do_resumo_semanal_comeca_na_segunda");
            registrarEnvio(banco, tinhaDesligado, "2026-11-30");
            registrarEnvio(banco, recebia, "2026-12-07");
        } finally {
            jdbcDaSuite.sql("DROP DATABASE " + nome + " WITH (FORCE)").update();
        }
    }

    private static UUID administrador(JdbcClient banco, boolean recebeResumo) {
        UUID id = UUID.randomUUID();
        banco.sql("INSERT INTO usuario (id, conta_id, nome, perfil, recebe_resumo)"
                        + " VALUES (:id, :conta, 'Ana', 'ADMIN', :recebe)")
                .param("id", id)
                .param("conta", CONTA)
                .param("recebe", recebeResumo)
                .update();
        return id;
    }

    private static void registrarEnvio(JdbcClient banco, UUID usuario, String semana) {
        banco.sql("INSERT INTO envio_do_resumo_semanal (id, conta_id, usuario_id, semana,"
                        + " enviado_em) VALUES (:id, :conta, :usuario, CAST(:semana AS date), now())")
                .param("id", UUID.randomUUID())
                .param("conta", CONTA)
                .param("usuario", usuario)
                .param("semana", semana)
                .update();
    }

    private void migrarAte(String url, String versao) {
        Flyway.configure()
                .dataSource(url, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target(versao)
                .load()
                .migrate();
    }
}
