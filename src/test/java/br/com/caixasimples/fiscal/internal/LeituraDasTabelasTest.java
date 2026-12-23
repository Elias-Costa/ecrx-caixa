package br.com.caixasimples.fiscal.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A leitura dos dois arquivos oficiais, sobre amostras pequenas na forma deles. A da classificação é a
 * que o teste do script de extração também confere.
 */
class LeituraDasTabelasTest {

    @Test
    @DisplayName("a NCM perde os pontos do código e o fim de quem está em vigor, e as marcas viram texto")
    void leNcm() {
        LocalDate inicio = LocalDate.of(2022, 4, 1);

        assertThat(LeituraDasTabelas.ncm(amostra("ncm.json").getBytes(StandardCharsets.UTF_8)))
                .containsExactly(
                        new NcmEntity.Dados("21", "Preparações alimentícias diversas", inicio, null),
                        new NcmEntity.Dados("2106",
                                "Preparações com Bacillus, vitamina B12 e SiO2.", inicio, null),
                        new NcmEntity.Dados("21069090", "-- Outros, com 80 g/m² e 10⁻⁶ cm", inicio,
                                LocalDate.of(2026, 6, 30)));
    }

    @Test
    @DisplayName("a classificação sai com as reduções em duas casas e o que não tem fim nem link, nulo")
    void leClassificacao() {
        assertThat(LeituraDasTabelas.classificacao(
                amostra("classificacao.json").getBytes(StandardCharsets.UTF_8)))
                .containsExactly(
                        new ClassificacaoTributariaEntity.Dados("000001", "000",
                                "Tributação integral", "Tributação integral",
                                "Situações tributadas integralmente; inclui o balcão.",
                                new BigDecimal("0.00"), new BigDecimal("0.00"), true, true, true,
                                LocalDate.of(2025, 5, 5), null, LocalDate.of(2026, 6, 22),
                                "https://exemplo.test/lei#art4"),
                        new ClassificacaoTributariaEntity.Dados("200032", "200",
                                "Alíquota reduzida", "Alimentos com alíquota reduzida",
                                "Fornecimento de alimentos com redução de alíquota.",
                                new BigDecimal("60.00"), new BigDecimal("60.00"), true, true, false,
                                LocalDate.of(2026, 1, 1), null, LocalDate.of(2026, 6, 22), null),
                        new ClassificacaoTributariaEntity.Dados("200099", "200",
                                "Alíquota reduzida", "Regra antiga",
                                "Regra que valeu até o fim da vigência.", new BigDecimal("12.50"),
                                new BigDecimal("30.00"), false, false, true,
                                LocalDate.of(2025, 5, 5), LocalDate.of(2026, 1, 1),
                                LocalDate.of(2026, 10, 30), "https://exemplo.test/lei#art9"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "2106.90.90   | 2106.9A.90     | Linha 3, código 2106.9A.90: Codigo não tem de 2 a 8 dígitos",
        "2106.90.90   | 21.06          | Linha 3, código 21.06: código repetido",
        "30/06/2026   | 31/06/2026     | Linha 3, código 2106.90.90: Data_Fim não é uma data",
        "30/06/2026   | 2026-06-30     | Data_Fim não é uma data",
        "<i>Bacillus  | <b>Bacillus    | Linha 2, código 21.06: Descricao com marca desconhecida",
        "<sup>2</sup> | <sup>n</sup>   | Linha 3, código 2106.90.90: Descricao com sobrescrito desconhecido",
        "Descricao    | Descritivo     | Linha 1, código 21: Descricao ausente ou sem texto",
        "Nomenclaturas | Itens         | não tem a lista Nomenclaturas"
    })
    @DisplayName("a linha fora da forma recusa a tabela NCM inteira, com o código dela")
    void recusaNcm(String de, String por, String recusa) {
        String estragada = trocar(amostra("ncm.json"), de, por);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> LeituraDasTabelas.ncm(estragada.getBytes(StandardCharsets.UTF_8)))
                .withMessageContaining(recusa);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "'\"codigo\": \"200032\"'  | '\"codigo\": \"410032\"' | código 410032: codigo não começa pelo cst",
        "'\"codigo\": \"200099\"'  | '\"codigo\": \"200032\"' | Linha 3, código 200032: código repetido",
        "'\"codigo\": \"000001\"'  | '\"codigo\": \"00001\"'  | código 00001: codigo não tem 6 dígitos",
        "'\"reducaoDoIbs\": 12.5'  | '\"reducaoDoIbs\": 100.5' | código 200099: reducaoDoIbs fora de 0 a 100",
        "'\"reducaoDoIbs\": 12.5'  | '\"reducaoDoIbs\": 12.555' | reducaoDoIbs com mais de duas casas",
        "'\"reducaoDoIbs\": 12.5'  | '\"reducaoDoIbs\": \"12\"' | reducaoDoIbs ausente ou sem número",
        "'\"valeNaNfce\": true'    | '\"valeNaNfce\": null'   | código 000001: valeNaNfce ausente",
        "'\"publicadaEm\": \"2026-10-30\"' | '\"publicadaEm\": null' | código 200099: publicadaEm ausente",
        "classificacoes            | itens                    | não tem a lista classificacoes"
    })
    @DisplayName("a linha fora da forma recusa a tabela de classificação inteira, com o código dela")
    void recusaClassificacao(String de, String por, String recusa) {
        String estragada = trocar(amostra("classificacao.json"), de, por);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> LeituraDasTabelas.classificacao(
                        estragada.getBytes(StandardCharsets.UTF_8)))
                .withMessageContaining(recusa);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "[]", "{}", "{\"Nomenclaturas\": []}", "{\"Nomenclaturas\": [",
        "<html></html>"})
    @DisplayName("o arquivo vazio, sem linhas ou que não é JSON é recusado")
    void recusaArquivoSemTabela(String conteudo) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> LeituraDasTabelas.ncm(conteudo.getBytes(StandardCharsets.UTF_8)))
                .withMessageStartingWith("O arquivo não");
    }

    private static String trocar(String texto, String de, String por) {
        assertThat(texto).contains(de);
        return texto.replaceFirst(Pattern.quote(de),
                Matcher.quoteReplacement(por));
    }

    static String amostra(String nome) {
        try (InputStream arquivo = LeituraDasTabelasTest.class.getResourceAsStream(
                "/fiscal/" + nome)) {
            return new String(arquivo.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ilegivel) {
            throw new IllegalStateException("amostra ilegivel: " + nome, ilegivel);
        }
    }
}
