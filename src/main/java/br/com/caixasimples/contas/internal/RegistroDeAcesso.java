package br.com.caixasimples.contas.internal;

import br.com.caixasimples.shared.ContaId;
import br.com.caixasimples.shared.EventoDeSeguranca;
import br.com.caixasimples.shared.PilhaSemMensagens;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * O registro de acesso que o Marco Civil da Internet manda guardar por seis meses: uma linha por uso
 * da aplicação, com o instante, a Conta, o Usuário, o IP e a porta lógica de origem.
 *
 * <p>A linha é {@code instante=2026-11-28T23:15:02.123Z conta=... usuario=... origem=... porta=...},
 * com o instante em UTC, para não haver dúvida de fuso ao cruzá-la com o registro da operadora de quem
 * acessou. Leva ids, nunca nome, e-mail ou contato: o id só se liga a uma pessoa pelo banco. A origem
 * passa pela mesma limpeza dos eventos de segurança, e a porta desconhecida deixa o campo de fora.
 *
 * <p>Cada dia UTC tem o próprio arquivo, {@code acessos-AAAA-MM-DD.log}, criado só com a leitura e a
 * escrita do dono. Quem cifra o dia fechado e o apaga depois dos seis meses é uma tarefa da máquina,
 * fora da aplicação, porque a chave que decifra não fica no servidor.
 *
 * <p>Sem a pasta configurada, a guarda está desligada e nada é escrito. Com ela, a aplicação não sobe
 * se a pasta não existir ou não aceitar escrita: guardar é obrigação legal, e a pasta errada tem de
 * aparecer no deploy. Com a aplicação de pé, a linha que não grava vai ao log como erro, sem a
 * mensagem da exceção, e a requisição segue: o balcão não para por causa do registro.
 *
 * <p>Cada linha abre o arquivo, acrescenta e fecha, sem buffer na aplicação, e uma trava põe as linhas
 * em fila. A trava é explícita, e não {@code synchronized}, para a espera não prender a thread de
 * plataforma que carrega a thread virtual da requisição.
 */
@Component
public class RegistroDeAcesso {

    private static final Logger log = LoggerFactory.getLogger(RegistroDeAcesso.class);

    private static final DateTimeFormatter INSTANTE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSX").withZone(ZoneOffset.UTC);

    /** Nula quando a guarda está desligada. */
    private final Path pasta;

    private final Clock relogio;

    private final ReentrantLock fila = new ReentrantLock();

    @Autowired
    RegistroDeAcesso(@Value("${ecrx-caixa.registro-de-acesso.diretorio:}") String pasta) {
        this(pasta, Clock.systemUTC());
    }

    RegistroDeAcesso(String pasta, Clock relogio) {
        this.relogio = relogio;
        if (pasta == null || pasta.isBlank()) {
            this.pasta = null;
            // Desligada nada falha; esta linha é o único sinal de que a guarda não está valendo.
            log.info("registro_de_acesso.desligado motivo=sem_pasta");
            return;
        }
        Path caminho = Path.of(pasta);
        if (!Files.isDirectory(caminho) || !Files.isWritable(caminho)) {
            throw new IllegalStateException(
                    "A pasta dos registros de acesso não existe ou não aceita escrita: " + pasta);
        }
        this.pasta = caminho;
        log.info("registro_de_acesso.ligado");
    }

    /**
     * @param origem o IP que o servidor leu da cadeia de proxies confiáveis
     * @param porta a porta lógica de origem, ou nula quando não se sabe
     */
    public void registrar(ContaId conta, UUID usuario, String origem, Integer porta) {
        if (pasta == null) {
            return;
        }
        Instant agora = relogio.instant();
        byte[] conteudo = (linha(agora, conta, usuario, origem, porta) + "\n")
                .getBytes(StandardCharsets.UTF_8);
        Path arquivo = pasta.resolve("acessos-" + LocalDate.ofInstant(agora, ZoneOffset.UTC) + ".log");

        fila.lock();
        try {
            if (Files.notExists(arquivo)) {
                criar(arquivo);
            }
            Files.write(arquivo, conteudo, StandardOpenOption.APPEND);
        } catch (IOException erro) {
            log.error("registro_de_acesso.falhou {}", PilhaSemMensagens.de(erro));
        } finally {
            fila.unlock();
        }
    }

    static String linha(Instant instante, ContaId conta, UUID usuario, String origem, Integer porta) {
        StringBuilder linha = new StringBuilder()
                .append("instante=").append(INSTANTE.format(instante))
                .append(" conta=").append(conta)
                .append(" usuario=").append(usuario)
                .append(" origem=").append(EventoDeSeguranca.limpo(origem));
        if (porta != null) {
            linha.append(" porta=").append(porta);
        }
        return linha.toString();
    }

    /**
     * O sistema de arquivos do Windows, onde se desenvolve, não tem a permissão POSIX; o do contêiner
     * tem, e o arquivo nasce só do dono.
     */
    private static void criar(Path arquivo) throws IOException {
        if (arquivo.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createFile(arquivo,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } else {
            Files.createFile(arquivo);
        }
    }
}
