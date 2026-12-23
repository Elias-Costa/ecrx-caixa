package br.com.caixasimples.fiscal.internal;

import br.com.caixasimples.shared.FusoDeReferencia;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Traz para o banco a tabela NCM e a de classificação tributária, dos arquivos que o mantenedor baixou.
 *
 * <p>Roda apenas sob o perfil {@code importar-tabelas-fiscais}, numa execução avulsa. <strong>Sem a opção
 * de gravar, só confere:</strong> faz o mesmo caminho, inclusive as conferências do banco, conta o que
 * mudaria e desfaz a transação. Um arquivo truncado aparece ali, como milhares de linhas encerradas,
 * antes de estragar a tabela.
 *
 * <p>Os dois arquivos são lidos e conferidos inteiros antes da transação, e gravados numa só: ou as duas
 * tabelas mudam, ou nenhuma.
 *
 * <p>Nenhuma linha é apagada. O código que saiu do arquivo ganha fim de vigência no dia da importação,
 * porque um produto pode apontar para ele; se voltar num arquivo seguinte, volta com os dados publicados.
 */
@Component
@Profile("importar-tabelas-fiscais")
@EnableConfigurationProperties(PropriedadesDaImportacaoDasTabelas.class)
class ImportacaoDasTabelasDoMantenedor implements ApplicationRunner {

    private static final Logger log =
            LoggerFactory.getLogger(ImportacaoDasTabelasDoMantenedor.class);

    private final PropriedadesDaImportacaoDasTabelas propriedades;
    private final NcmRepository ncm;
    private final ClassificacaoTributariaRepository classificacoes;
    private final TransactionTemplate transacao;

    ImportacaoDasTabelasDoMantenedor(PropriedadesDaImportacaoDasTabelas propriedades,
            NcmRepository ncm, ClassificacaoTributariaRepository classificacoes,
            TransactionTemplate transacao) {
        this.propriedades = propriedades;
        this.ncm = ncm;
        this.classificacoes = classificacoes;
        this.transacao = transacao;
    }

    @Override
    public void run(ApplicationArguments argumentos) {
        boolean temNcm = informado(propriedades.ncm());
        boolean temClassificacao = informado(propriedades.classificacao());
        if (!temNcm && !temClassificacao) {
            throw new IllegalStateException("Informe ecrx-caixa.tabelas-fiscais.ncm,"
                    + " ecrx-caixa.tabelas-fiscais.classificacao ou os dois");
        }
        List<NcmEntity.Dados> daNcm = temNcm
                ? LeituraDasTabelas.ncm(conteudo(propriedades.ncm())) : List.of();
        List<ClassificacaoTributariaEntity.Dados> daClassificacao = temClassificacao
                ? LeituraDasTabelas.classificacao(conteudo(propriedades.classificacao()))
                : List.of();

        LocalDate hoje = LocalDate.now(FusoDeReferencia.DO_BALCAO);
        List<String> resultado = transacao.execute(status -> {
            List<String> contagens = new ArrayList<>();
            // A tabela sem arquivo não é tocada: a lista vazia encerraria todos os códigos dela.
            if (temNcm) {
                contagens.add("NCM: " + atualizar(ncm, daNcm, NcmEntity::new, hoje));
            }
            if (temClassificacao) {
                contagens.add("Classificação tributária: " + atualizar(classificacoes,
                        daClassificacao, ClassificacaoTributariaEntity::new, hoje));
            }
            if (!propriedades.gravar()) {
                status.setRollbackOnly();
            }
            return contagens;
        });

        resultado.forEach(log::info);
        log.info(propriedades.gravar() ? "Tabelas fiscais gravadas"
                : "Só conferência: nada foi gravado. Para gravar, rode de novo com"
                        + " ecrx-caixa.tabelas-fiscais.gravar=true");
    }

    private static <D extends LinhaOficial.Dados, L extends LinhaOficial<D>> Contagem atualizar(
            JpaRepository<L, UUID> tabela, List<D> publicadas, Function<D, L> linhaNova,
            LocalDate hoje) {
        Map<String, L> foraDoArquivo = new HashMap<>();
        for (L gravada : tabela.findAll()) {
            foraDoArquivo.put(gravada.paraDados().codigo(), gravada);
        }

        List<L> novas = new ArrayList<>();
        int alteradas = 0;
        int iguais = 0;
        for (D publicada : publicadas) {
            L gravada = foraDoArquivo.remove(publicada.codigo());
            if (gravada == null) {
                novas.add(linhaNova.apply(publicada));
            } else if (gravada.paraDados().equals(publicada)) {
                iguais++;
            } else {
                gravada.atualizar(publicada);
                alteradas++;
            }
        }

        int encerradas = 0;
        for (L ausente : foraDoArquivo.values()) {
            LocalDate fim = ausente.getFimDaVigencia();
            // A que já terminou guarda o dia em que terminou, e não o da última importação.
            if (fim == null || fim.isAfter(hoje)) {
                ausente.encerrar(hoje);
                encerradas++;
            }
        }

        tabela.saveAll(novas);
        // As recusas do banco aparecem aqui, também na conferência, que desfaz a transação depois.
        tabela.flush();
        return new Contagem(novas.size(), alteradas, encerradas, iguais);
    }

    private static boolean informado(String caminho) {
        return caminho != null && !caminho.isBlank();
    }

    private static byte[] conteudo(String caminho) {
        try {
            return Files.readAllBytes(Path.of(caminho.trim()));
        } catch (IOException ilegivel) {
            throw new UncheckedIOException("Não consegui ler o arquivo " + caminho, ilegivel);
        }
    }

    /** O que a importação fez, ou faria, com uma tabela. */
    private record Contagem(int novas, int alteradas, int encerradas, int iguais) {

        @Override
        public String toString() {
            return novas + " novas, " + alteradas + " alteradas, " + encerradas + " encerradas, "
                    + iguais + " iguais";
        }
    }
}
