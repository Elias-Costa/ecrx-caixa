package br.com.caixasimples.contas.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import br.com.caixasimples.shared.ContaId;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * A linha do registro de acesso e o arquivo de cada dia, sem Spring: o relógio é fixo, e a pasta é
 * temporária. O caminho pela borda HTTP, com o proxy, está em {@code RegistroDeAcessoNaBordaTest}.
 */
@ExtendWith(OutputCaptureExtension.class)
class RegistroDeAcessoTest {

    private static final ContaId CONTA = ContaId.de("7d3f1c2a-5b6e-4f80-9a1b-2c3d4e5f6a7b");
    private static final UUID USUARIO = UUID.fromString("0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");

    @TempDir
    Path pasta;

    @Test
    @DisplayName("a linha leva o instante em UTC com milissegundos, a Conta, o Usuário, a origem e a porta")
    void linhaCompleta() throws Exception {
        registro("2026-11-28T23:15:02.123Z").registrar(CONTA, USUARIO, "203.0.113.7", 51234);

        assertThat(conteudo("acessos-2026-11-28.log")).isEqualTo(
                "instante=2026-11-28T23:15:02.123Z conta=7d3f1c2a-5b6e-4f80-9a1b-2c3d4e5f6a7b"
                        + " usuario=0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d origem=203.0.113.7 porta=51234\n");
    }

    @Test
    @DisplayName("o segundo cheio sai com os três zeros, para toda linha ter o mesmo formato")
    void milissegundosZerados() throws Exception {
        registro("2026-11-28T08:00:00Z").registrar(CONTA, USUARIO, "203.0.113.7", 40000);

        assertThat(conteudo("acessos-2026-11-28.log"))
                .startsWith("instante=2026-11-28T08:00:00.000Z ");
    }

    @Test
    @DisplayName("cada dia UTC tem o próprio arquivo, e as linhas do mesmo dia se acumulam")
    void arquivoPorDiaUtc() throws Exception {
        registro("2026-11-28T23:59:59.999Z").registrar(CONTA, USUARIO, "203.0.113.7", 1);
        registro("2026-11-29T00:00:00.000Z").registrar(CONTA, USUARIO, "203.0.113.7", 2);
        registro("2026-11-29T02:59:59.000Z").registrar(CONTA, USUARIO, "203.0.113.7", 3);

        assertThat(linhas("acessos-2026-11-28.log")).hasSize(1).allMatch(l -> l.endsWith(" porta=1"));
        // Ainda dia 28 em Brasília: o dia do arquivo é o UTC, como o instante da linha.
        assertThat(linhas("acessos-2026-11-29.log")).hasSize(2);
    }

    @Test
    @DisplayName("um espaço na origem não forja outro campo")
    void origemForjadaELimpa() throws Exception {
        registro("2026-11-28T12:00:00Z").registrar(CONTA, USUARIO, "203.0.113.7 porta=1\nx", 2);

        assertThat(conteudo("acessos-2026-11-28.log"))
                .contains(" origem=203.0.113.7_porta_1_x porta=2\n");
    }

    @Test
    @DisplayName("sem a porta, o campo fica de fora")
    void semPorta() throws Exception {
        registro("2026-11-28T12:00:00Z").registrar(CONTA, USUARIO, "203.0.113.7", null);

        assertThat(conteudo("acessos-2026-11-28.log")).endsWith(" origem=203.0.113.7\n");
    }

    @Test
    @DisplayName("linhas escritas ao mesmo tempo saem inteiras, uma por linha")
    void escritaSimultanea() throws Exception {
        RegistroDeAcesso registro = registro("2026-11-28T12:00:00Z");
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            IntStream.rangeClosed(1, 500).forEach(porta -> threads.submit(
                    () -> registro.registrar(CONTA, USUARIO, "203.0.113.7", porta)));
        }

        List<String> linhas = linhas("acessos-2026-11-28.log");
        assertThat(linhas).hasSize(500)
                .allMatch(l -> l.matches("instante=\\S+ conta=\\S+ usuario=\\S+ origem=203\\.0\\.113\\.7"
                        + " porta=\\d+"));
        assertThat(linhas.stream().map(l -> l.substring(l.lastIndexOf('=') + 1)).distinct()).hasSize(500);
    }

    @Test
    @DisplayName("no sistema de arquivos POSIX, o arquivo nasce só com a leitura e a escrita do dono")
    void soDoDono() throws Exception {
        assumeTrue(pasta.getFileSystem().supportedFileAttributeViews().contains("posix"));

        registro("2026-11-28T12:00:00Z").registrar(CONTA, USUARIO, "203.0.113.7", 2);

        assertThat(PosixFilePermissions.toString(
                Files.getPosixFilePermissions(pasta.resolve("acessos-2026-11-28.log"))))
                .isEqualTo("rw-------");
    }

    @Test
    @DisplayName("sem pasta configurada, a guarda está desligada, diz isso no log e não escreve nada")
    void desligada(CapturedOutput saida) {
        RegistroDeAcesso registro = new RegistroDeAcesso("", relogio("2026-11-28T12:00:00Z"));

        assertThatCode(() -> registro.registrar(CONTA, USUARIO, "203.0.113.7", 2))
                .doesNotThrowAnyException();
        assertThat(saida.getAll()).contains("registro_de_acesso.desligado motivo=sem_pasta");
    }

    @Test
    @DisplayName("com a pasta configurada e inexistente, a aplicação não sobe")
    void pastaInexistenteImpedeAPartida() {
        String inexistente = pasta.resolve("nao-existe").toString();

        assertThatThrownBy(() -> new RegistroDeAcesso(inexistente, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("não existe ou não aceita escrita");
    }

    @Test
    @DisplayName("com um arquivo no lugar da pasta, a aplicação não sobe")
    void arquivoNoLugarDaPasta() throws Exception {
        Path arquivo = Files.createFile(pasta.resolve("um-arquivo"));

        assertThatThrownBy(() -> new RegistroDeAcesso(arquivo.toString(), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("a linha que não grava vai ao log como erro, sem mensagem, e quem pediu segue")
    void falhaDeEscritaNaoInterrompe(CapturedOutput saida) throws Exception {
        Path sumira = Files.createDirectory(pasta.resolve("sumira"));
        RegistroDeAcesso registro = new RegistroDeAcesso(sumira.toString(),
                relogio("2026-11-28T12:00:00Z"));
        Files.delete(sumira);

        assertThatCode(() -> registro.registrar(CONTA, USUARIO, "203.0.113.7", 2))
                .doesNotThrowAnyException();
        assertThat(saida.getAll())
                .contains("registro_de_acesso.falhou java.nio.file.NoSuchFileException")
                .doesNotContain(sumira.toString());
    }

    private RegistroDeAcesso registro(String instante) {
        return new RegistroDeAcesso(pasta.toString(), relogio(instante));
    }

    private static Clock relogio(String instante) {
        return Clock.fixed(Instant.parse(instante), ZoneOffset.UTC);
    }

    private String conteudo(String arquivo) throws Exception {
        return Files.readString(pasta.resolve(arquivo), StandardCharsets.UTF_8);
    }

    private List<String> linhas(String arquivo) throws Exception {
        return Files.readAllLines(pasta.resolve(arquivo), StandardCharsets.UTF_8);
    }
}
