package br.com.caixasimples.fiscal.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.shared.FusoDeReferencia;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A importação das tabelas oficiais contra o banco de verdade, montada à mão com os beans do contexto,
 * como as outras execuções avulsas: com o perfil dela, a subida do contexto já rodaria a importação.
 */
@ExtendWith(OutputCaptureExtension.class)
class ImportacaoDasTabelasDoMantenedorTest extends TesteDeIntegracao {

    @Autowired NcmRepository ncm;
    @Autowired ClassificacaoTributariaRepository classificacoes;
    @Autowired TransactionTemplate transacao;

    @TempDir Path pasta;

    /** As tabelas são da plataforma, e não de uma Conta: sem isto, um teste veria as linhas do outro. */
    @AfterEach
    void esvaziarTabelas() {
        ncm.deleteAllInBatch();
        classificacoes.deleteAllInBatch();
    }

    @Test
    @DisplayName("sem a opção de gravar, conta o que faria e não grava nada")
    void soConfere(CapturedOutput logs) {
        importar(arquivoDaNcm(), arquivoDaClassificacao(), false);

        assertThat(ncm.count()).isZero();
        assertThat(classificacoes.count()).isZero();
        assertThat(logs.getAll())
                .contains("NCM: 3 novas, 0 alteradas, 0 encerradas, 0 iguais")
                .contains("Classificação tributária: 3 novas, 0 alteradas, 0 encerradas, 0 iguais")
                .contains("Só conferência: nada foi gravado")
                .doesNotContain("Tabelas fiscais gravadas");
    }

    @Test
    @DisplayName("grava as duas tabelas como lidas, e o mesmo arquivo de novo não muda nada")
    void gravaERepete(CapturedOutput logs) {
        importar(arquivoDaNcm(), arquivoDaClassificacao(), true);

        assertThat(ncm.findAll()).extracting(NcmEntity::paraDados)
                .containsExactlyInAnyOrderElementsOf(LeituraDasTabelas.ncm(
                        bytes(arquivoDaNcm())));
        assertThat(classificacoes.findAll()).extracting(ClassificacaoTributariaEntity::paraDados)
                .containsExactlyInAnyOrderElementsOf(LeituraDasTabelas.classificacao(
                        bytes(arquivoDaClassificacao())));

        importar(arquivoDaNcm(), arquivoDaClassificacao(), true);

        assertThat(ncm.count()).isEqualTo(3);
        assertThat(classificacoes.count()).isEqualTo(3);
        assertThat(logs.getAll())
                .contains("Tabelas fiscais gravadas")
                .contains("NCM: 0 novas, 0 alteradas, 0 encerradas, 3 iguais")
                .contains("Classificação tributária: 0 novas, 0 alteradas, 0 encerradas, 3 iguais");
    }

    @Test
    @DisplayName("o arquivo seguinte altera pelo código, inclui o novo e encerra o que saiu, sem apagar")
    void atualiza(CapturedOutput logs) {
        importar(arquivoDaNcm(), null, true);
        Map<String, UUID> idsDeAntes = idsPorCodigo();
        LocalDate antes = LocalDate.now(FusoDeReferencia.DO_BALCAO);

        // A posição 21.06 sai, o capítulo 21 muda de texto e entra o 22.
        String seguinte = """
                {"Nomenclaturas": [
                  {"Codigo": "21", "Descricao": "Preparações alimentícias", "Data_Inicio": "01/04/2022",
                   "Data_Fim": "31/12/9999"},
                  {"Codigo": "22", "Descricao": "Bebidas", "Data_Inicio": "01/04/2022",
                   "Data_Fim": "31/12/9999"}]}
                """;
        importar(arquivo("seguinte.json", seguinte), null, true);

        LocalDate depois = LocalDate.now(FusoDeReferencia.DO_BALCAO);
        Map<String, NcmEntity.Dados> linhas = porCodigo();
        assertThat(linhas).hasSize(4);
        assertThat(linhas.get("21").descricao()).isEqualTo("Preparações alimentícias");
        assertThat(linhas.get("22").fimDaVigencia()).isNull();
        assertThat(linhas.get("2106").fimDaVigencia()).isBetween(antes, depois);
        assertThat(linhas.get("2106").descricao()).contains("vitamina B12");
        // Já tinha terminado antes: guarda o dia dela.
        assertThat(linhas.get("21069090").fimDaVigencia()).isEqualTo(LocalDate.of(2026, 6, 30));
        assertThat(idsPorCodigo()).containsAllEntriesOf(idsDeAntes);
        assertThat(logs.getAll())
                .contains("NCM: 1 novas, 1 alteradas, 1 encerradas, 0 iguais");

        importar(arquivoDaNcm(), null, true);

        assertThat(porCodigo().get("2106").fimDaVigencia()).isNull();
    }

    @Test
    @DisplayName("a tabela sem arquivo fica como está")
    void tabelaSemArquivoNaoMuda(CapturedOutput logs) {
        importar(arquivoDaNcm(), null, true);

        importar(null, arquivoDaClassificacao(), true);

        assertThat(porCodigo().get("21").fimDaVigencia()).isNull();
        assertThat(ncm.count()).isEqualTo(3);
        assertThat(classificacoes.count()).isEqualTo(3);
        assertThat(logs.getAll().split("NCM: ", -1)).hasSize(2);
    }

    @Test
    @DisplayName("um arquivo fora da forma não grava nem a outra tabela")
    void arquivoRuimNaoGravaNada() {
        Path ruim = arquivo("ruim.json", LeituraDasTabelasTest.amostra("classificacao.json")
                .replace("\"200099\"", "\"200032\""));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> importar(arquivoDaNcm(), ruim, true))
                .withMessageContaining("código repetido");

        assertThat(ncm.count()).isZero();
        assertThat(classificacoes.count()).isZero();
    }

    @Test
    @DisplayName("sem nenhum arquivo, diz o que falta")
    void semArquivo() {
        assertThatIllegalStateException()
                .isThrownBy(() -> importar(null, null, true))
                .withMessageContaining("ecrx-caixa.tabelas-fiscais.ncm");
    }

    private void importar(Path daNcm, Path daClassificacao, boolean gravar) {
        PropriedadesDaImportacaoDasTabelas propriedades = new PropriedadesDaImportacaoDasTabelas(
                daNcm == null ? "" : daNcm.toString(),
                daClassificacao == null ? "" : daClassificacao.toString(), gravar);
        new ImportacaoDasTabelasDoMantenedor(propriedades, ncm, classificacoes, transacao)
                .run(new DefaultApplicationArguments());
    }

    private Map<String, NcmEntity.Dados> porCodigo() {
        return ncm.findAll().stream().map(NcmEntity::paraDados)
                .collect(Collectors.toMap(NcmEntity.Dados::codigo, dados -> dados));
    }

    private Map<String, UUID> idsPorCodigo() {
        return ncm.findAll().stream()
                .collect(Collectors.toMap(linha -> linha.paraDados().codigo(), NcmEntity::getId));
    }

    private Path arquivoDaNcm() {
        return arquivo("ncm.json", LeituraDasTabelasTest.amostra("ncm.json"));
    }

    private Path arquivoDaClassificacao() {
        return arquivo("classificacao.json", LeituraDasTabelasTest.amostra("classificacao.json"));
    }

    private Path arquivo(String nome, String conteudo) {
        try {
            return Files.writeString(pasta.resolve(nome), conteudo);
        } catch (IOException falha) {
            throw new IllegalStateException(falha);
        }
    }

    private static byte[] bytes(Path arquivo) {
        try {
            return Files.readAllBytes(arquivo);
        } catch (IOException falha) {
            throw new IllegalStateException(falha);
        }
    }
}
