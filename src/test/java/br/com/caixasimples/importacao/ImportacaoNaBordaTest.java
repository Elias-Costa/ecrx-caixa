package br.com.caixasimples.importacao;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import br.com.caixasimples.ia.ModeloDeLinguagemDeTeste;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.ObjectMapper;

/**
 * A foto em multipart contra o servidor de verdade. Pelo MockMvc o multipart chega já separado em
 * partes, sem passar pelo leitor do servidor nem pelo limite dele; aqui passa, com o tamanho declarado e
 * em partes, sem tamanho. Sobe numa porta real, no mesmo contexto dos outros testes de borda.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ImportacaoNaBordaTest extends TesteDeIntegracao {

    private static final String SENHA = "uma senha longa de teste";
    private static final String FRONTEIRA = "fronteira-da-foto-do-catalogo";

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @LocalServerPort
    private int porta;

    @Autowired private ObjectMapper json;
    @Autowired private CriadorDeContaDeTeste criador;
    @Autowired private ModeloDeLinguagemDeTeste modelo;

    @AfterEach
    void restaurar() {
        modelo.restaurar();
    }

    @Test
    @DisplayName("a foto de 300 KB em multipart chega inteira ao provedor e volta em rascunho")
    void fotoDentroDoLimite() throws Exception {
        String token = entrar(criador.criar("Cafeteria Aurora", SENHA));
        byte[] foto = jpegCom(300 * 1024);

        HttpResponse<String> resposta = enviar(comTamanho(token, multipart(foto)));

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(json.readTree(resposta.body()).path("itens").size()).isEqualTo(2);
        assertThat(modelo.pedidos()).singleElement()
                .satisfies(pedido -> assertThat(pedido.jpeg()).isEqualTo(foto));
    }

    @Test
    @DisplayName("acima de 512 KB, com o tamanho declarado ou em partes, a foto recebe 413 em texto de tela")
    void fotoAcimaDoLimite() throws Exception {
        String token = entrar(criador.criar("Cafeteria Aurora", SENHA));
        byte[] corpo = multipart(jpegCom(600 * 1024));

        HttpResponse<String> declarado = enviar(comTamanho(token, corpo));
        HttpResponse<String> emPartes = enviar(emPartes(token, corpo));

        for (HttpResponse<String> resposta : List.of(declarado, emPartes)) {
            assertThat(resposta.statusCode()).isEqualTo(413);
            assertThat(json.readTree(resposta.body()).path("detail").asString())
                    .isEqualTo("O pedido tem mais de 512 KB, o limite desta rota.");
        }
        assertThat(modelo.pedidos()).isEmpty();
    }

    private String entrar(ContaCriada conta) throws IOException, InterruptedException {
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(endereco("/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                        Map.of("email", conta.email(), "senha", conta.senha()))))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).isEqualTo(200);
        return json.readTree(login.body()).path("token").asString();
    }

    /** Um JPEG de mentira do tamanho pedido: o começo de todo JPEG e o resto preenchido. */
    private static byte[] jpegCom(int tamanho) {
        byte[] foto = new byte[tamanho];
        foto[0] = (byte) 0xFF;
        foto[1] = (byte) 0xD8;
        foto[2] = (byte) 0xFF;
        for (int posicao = 3; posicao < tamanho; posicao++) {
            foto[posicao] = (byte) (posicao % 251);
        }
        return foto;
    }

    private static byte[] multipart(byte[] foto) throws IOException {
        ByteArrayOutputStream corpo = new ByteArrayOutputStream();
        corpo.write(("--" + FRONTEIRA + "\r\n"
                + "Content-Disposition: form-data; name=\"foto\"; filename=\"catalogo.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        corpo.write(foto);
        corpo.write(("\r\n--" + FRONTEIRA + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return corpo.toByteArray();
    }

    private HttpRequest comTamanho(String token, byte[] corpo) {
        return pedido(token).POST(HttpRequest.BodyPublishers.ofByteArray(corpo)).build();
    }

    private HttpRequest emPartes(String token, byte[] corpo) {
        return pedido(token)
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(corpo)))
                .build();
    }

    private HttpRequest.Builder pedido(String token) {
        return HttpRequest.newBuilder(endereco("/api/importacao/foto"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + FRONTEIRA);
    }

    private URI endereco(String caminho) {
        return URI.create("http://127.0.0.1:" + porta + caminho);
    }

    private HttpResponse<String> enviar(HttpRequest pedido) throws IOException, InterruptedException {
        return http.send(pedido, HttpResponse.BodyHandlers.ofString());
    }
}
