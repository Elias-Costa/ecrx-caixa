package br.com.caixasimples.contas.internal;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;

/**
 * O registro de acesso pela borda HTTP, com o servidor numa porta real: é o servidor, antes do Spring,
 * que lê a cadeia de proxies e marca a requisição vinda do proxy, e pelo MockMvc nada disso
 * aconteceria.
 *
 * <p>Só {@code 127.0.0.1} é proxy confiável neste contexto. A conexão que sai de {@code 127.0.0.1} faz o
 * papel do proxy da máquina, que escreve o {@code X-Forwarded-For} e a porta de origem; a que sai de
 * {@code 127.0.0.2}, também da própria máquina, faz o papel de quem chega sem passar pelo proxy e
 * escreve os mesmos cabeçalhos por conta própria. As requisições vão por socket, e não por um cliente
 * HTTP, para o teste saber de que endereço e de que porta cada conexão saiu.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class RegistroDeAcessoNaBordaTest extends TesteDeIntegracao {

    private static final String SENHA = "uma senha longa de teste";
    private static final String DO_PROXY = "127.0.0.1";
    private static final String DE_FORA = "127.0.0.2";

    private static final Path PASTA = pastaTemporaria();

    @DynamicPropertySource
    static void guardaLigada(DynamicPropertyRegistry registro) {
        registro.add("ecrx-caixa.registro-de-acesso.diretorio", PASTA::toString);
        registro.add("server.tomcat.remoteip.internal-proxies", () -> "127.0.0.1/32");
    }

    @AfterAll
    static void apagarPasta() throws IOException {
        try (Stream<Path> arquivos = Files.list(PASTA)) {
            for (Path arquivo : arquivos.toList()) {
                Files.delete(arquivo);
            }
        }
        Files.delete(PASTA);
    }

    @LocalServerPort
    private int porta;

    @Autowired
    private CriadorDeContaDeTeste criador;

    @Autowired
    private ObjectMapper json;

    @Test
    @DisplayName("pelo proxy, a linha leva a origem do X-Forwarded-For e a porta que o proxy escreveu")
    void pelaPortaDoProxy() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        String token = entrar(conta, "203.0.113.21");

        Resposta eu = pedir(DO_PROXY, "GET", "/api/auth/eu", null, Map.of(
                "Authorization", "Bearer " + token,
                "X-Forwarded-For", "203.0.113.21",
                PortaDeOrigem.CABECALHO, "4444"));

        assertThat(eu.status()).isEqualTo(200);
        assertThat(linhasDa(conta)).last().asString().matches(
                "instante=\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z conta=" + conta.contaId()
                        + " usuario=" + conta.usuarioId() + " origem=203\\.0\\.113\\.21 porta=4444");
    }

    @Test
    @DisplayName("de quem não é o proxy, os dois cabeçalhos são ignorados e vale a conexão")
    void foraDoProxyValeAConexao() throws Exception {
        ContaCriada conta = criador.criar("Loja da Esquina", SENHA);
        String token = entrar(conta, "203.0.113.22");

        Resposta eu = pedir(DE_FORA, "GET", "/api/auth/eu", null, Map.of(
                "Authorization", "Bearer " + token,
                "X-Forwarded-For", "198.51.100.99",
                PortaDeOrigem.CABECALHO, "4444"));

        assertThat(eu.status()).isEqualTo(200);
        assertThat(linhasDa(conta)).last().asString()
                .endsWith(" origem=" + DE_FORA + " porta=" + eu.portaLocal());
    }

    @Test
    @DisplayName("o login certo gera a linha, com a Conta e o Usuário da credencial e a porta do proxy")
    void loginCerto() throws Exception {
        ContaCriada conta = criador.criar("Padaria Central", SENHA);

        entrar(conta, "203.0.113.23");

        assertThat(linhasDa(conta)).singleElement().asString()
                .contains(" usuario=" + conta.usuarioId() + " origem=203.0.113.23 porta=5555");
    }

    @Test
    @DisplayName("o login recusado, o pedido sem token e o token recusado não geram linha")
    void recusasNaoGeramLinha() throws Exception {
        ContaCriada conta = criador.criar("Mercearia Sol", SENHA);
        Map<String, String> doProxy = Map.of(
                "X-Forwarded-For", "203.0.113.24", PortaDeOrigem.CABECALHO, "6666");

        Resposta recusado = pedir(DO_PROXY, "POST", "/api/auth/login",
                json.writeValueAsString(Map.of("email", conta.email(), "senha", "nao e a senha dela")),
                doProxy);
        Resposta semToken = pedir(DO_PROXY, "GET", "/api/auth/eu", null, doProxy);
        Map<String, String> tokenFalso = new LinkedHashMap<>(doProxy);
        tokenFalso.put("Authorization", "Bearer nao.e.um.token");
        Resposta falso = pedir(DO_PROXY, "GET", "/api/auth/eu", null, tokenFalso);

        assertThat(List.of(recusado.status(), semToken.status(), falso.status()))
                .containsExactly(401, 401, 401);
        assertThat(linhasDa(conta)).isEmpty();
        assertThat(todasAsLinhas()).noneMatch(linha -> linha.contains("origem=203.0.113.24 "));
    }

    /** O login pelo proxy, com a porta de origem fixa, e o token que ele devolve. */
    private String entrar(ContaCriada conta, String origem) throws Exception {
        Resposta login = pedir(DO_PROXY, "POST", "/api/auth/login",
                json.writeValueAsString(Map.of("email", conta.email(), "senha", SENHA)),
                Map.of("X-Forwarded-For", origem, PortaDeOrigem.CABECALHO, "5555"));
        assertThat(login.status()).isEqualTo(200);
        return json.readTree(login.corpo()).path("token").asString();
    }

    /**
     * Uma requisição HTTP/1.1 escrita à mão, de um endereço local escolhido, que fecha a conexão na
     * resposta.
     */
    private Resposta pedir(String deEndereco, String metodo, String caminho, String corpo,
            Map<String, String> cabecalhos) throws IOException {
        try (Socket socket = new Socket()) {
            socket.bind(new InetSocketAddress(InetAddress.getByName(deEndereco), 0));
            socket.connect(new InetSocketAddress(InetAddress.getByName(DO_PROXY), porta), 5_000);
            socket.setSoTimeout(15_000);

            byte[] bytesDoCorpo = corpo == null ? new byte[0] : corpo.getBytes(StandardCharsets.UTF_8);
            StringBuilder pedido = new StringBuilder()
                    .append(metodo).append(' ').append(caminho).append(" HTTP/1.1\r\n")
                    .append("Host: localhost\r\n")
                    .append("Connection: close\r\n");
            cabecalhos.forEach((nome, valor) -> pedido.append(nome).append(": ").append(valor).append("\r\n"));
            if (corpo != null) {
                pedido.append("Content-Type: application/json\r\n")
                        .append("Content-Length: ").append(bytesDoCorpo.length).append("\r\n");
            }
            pedido.append("\r\n");

            OutputStream saida = socket.getOutputStream();
            saida.write(pedido.toString().getBytes(StandardCharsets.ISO_8859_1));
            saida.write(bytesDoCorpo);
            saida.flush();

            InputStream entrada = socket.getInputStream();
            String resposta = new String(entrada.readAllBytes(), StandardCharsets.UTF_8);
            int status = Integer.parseInt(resposta.substring(9, 12));
            int fimDosCabecalhos = resposta.indexOf("\r\n\r\n");
            String cabecalhosDaResposta = resposta.substring(0, Math.max(fimDosCabecalhos, 0));
            String corpoDaResposta = fimDosCabecalhos < 0 ? "" : resposta.substring(fimDosCabecalhos + 4);
            if (cabecalhosDaResposta.toLowerCase().contains("transfer-encoding: chunked")) {
                corpoDaResposta = semPartes(corpoDaResposta);
            }
            return new Resposta(status, corpoDaResposta, socket.getLocalPort());
        }
    }

    /** Junta as partes de um corpo enviado em partes: tamanho em hexadecimal, a parte, e a seguinte. */
    private static String semPartes(String emPartes) {
        StringBuilder corpo = new StringBuilder();
        int posicao = 0;
        while (true) {
            int fimDoTamanho = emPartes.indexOf("\r\n", posicao);
            int tamanho = Integer.parseInt(emPartes.substring(posicao, fimDoTamanho).trim(), 16);
            if (tamanho == 0) {
                return corpo.toString();
            }
            corpo.append(emPartes, fimDoTamanho + 2, fimDoTamanho + 2 + tamanho);
            posicao = fimDoTamanho + 2 + tamanho + 2;
        }
    }

    private record Resposta(int status, String corpo, int portaLocal) {
    }

    private static List<String> linhasDa(ContaCriada conta) {
        return todasAsLinhas().stream()
                .filter(linha -> linha.contains(" conta=" + conta.contaId() + " "))
                .toList();
    }

    /** Todos os dias da pasta, porque o teste pode atravessar a meia-noite UTC. */
    private static List<String> todasAsLinhas() {
        try (Stream<Path> arquivos = Files.list(PASTA)) {
            List<String> linhas = new ArrayList<>();
            for (Path arquivo : arquivos.sorted().toList()) {
                linhas.addAll(Files.readAllLines(arquivo, StandardCharsets.UTF_8));
            }
            return linhas;
        } catch (IOException erro) {
            throw new UncheckedIOException(erro);
        }
    }

    private static Path pastaTemporaria() {
        try {
            return Files.createTempDirectory("registros-de-acesso");
        } catch (IOException erro) {
            throw new UncheckedIOException(erro);
        }
    }
}
