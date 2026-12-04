package br.com.caixasimples.importacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.caixa.application.SessaoCaixaService;
import br.com.caixasimples.contas.AutenticadorDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import br.com.caixasimples.ia.ModeloDeLinguagemDeTeste;
import br.com.caixasimples.ia.application.Funcionalidade;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.FalhaDoModelo;
import br.com.caixasimples.ia.application.Recurso;
import br.com.caixasimples.ia.internal.UsoDoModelo;
import br.com.caixasimples.ia.internal.UsoDoModelo.Resultado;
import br.com.caixasimples.ia.internal.UsoDoModeloRepository;
import br.com.caixasimples.importacao.application.LeituraDoCatalogoService;
import br.com.caixasimples.shared.FormatoDeTela;
import br.com.caixasimples.shared.FusoDeReferencia;
import br.com.caixasimples.shared.Money;
import br.com.caixasimples.shared.Perfil;
import br.com.caixasimples.shared.TenantContext;
import br.com.caixasimples.shared.UsuarioContext;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/**
 * A leitura do catálogo pela rota, com o provedor falso: o rascunho, as recusas antes do provedor, o
 * teto do dia, a falha do provedor e o que nunca é gravado.
 */
class ImportacaoHttpTest extends TesteDeIntegracao {

    private static final String SENHA = "uma senha longa de teste";

    /** Os três bytes do começo de todo JPEG e um resto qualquer: a rota só confere o começo. */
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3};

    @Autowired private MockMvc http;
    @Autowired private ObjectMapper json;
    @Autowired private CriadorDeContaDeTeste criador;
    @Autowired private AutenticadorDeTeste autenticador;
    @Autowired private ModeloDeLinguagemDeTeste modelo;
    @Autowired private UsoDoModeloRepository usos;
    @Autowired private LeituraDoCatalogoService leitura;
    @Autowired private SessaoCaixaService caixa;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MultipartProperties multipart;

    @AfterEach
    void restaurar() {
        modelo.restaurar();
        TenantContext.limpar();
        UsuarioContext.limpar();
    }

    @Test
    @DisplayName("a foto em multipart volta em rascunho, a mesma foto chega ao provedor, e o uso é registrado sem conteúdo")
    void fotoViraRascunho() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);

        http.perform(multipart("/api/importacao/foto").file(foto(JPEG)).with(autenticador.como(conta)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itens.length()").value(2))
                .andExpect(jsonPath("$.itens[0].nome").value("Café coado"))
                .andExpect(jsonPath("$.itens[0].preco").value(5.50))
                .andExpect(jsonPath("$.itens[0].tipo").value("PRODUTO"))
                .andExpect(jsonPath("$.itens[0].pendencias.length()").value(0))
                .andExpect(jsonPath("$.itens[1].unidade").doesNotExist())
                .andExpect(jsonPath("$.limiteAtingido").value(false));

        assertThat(modelo.pedidos()).singleElement()
                .satisfies(pedido -> assertThat(pedido.jpeg()).isEqualTo(JPEG));
        UsoDoModelo uso = conta.comoUsuario(() -> usos.findByDiaOrderByOrdemNoDia(hoje())).getFirst();
        assertThat(uso.getRecurso()).isEqualTo(Recurso.CATALOGO);
        assertThat(uso.getFuncionalidade()).isEqualTo(Funcionalidade.CATALOGO_POR_FOTO);
        assertThat(uso.getModelo()).isEqualTo("teste:modelo-falso");
        assertThat(uso.getOrdemNoDia()).isEqualTo(1);
        assertThat(uso.getResultado()).isEqualTo(Resultado.RASCUNHO);
        assertThat(uso.getItens()).isEqualTo(2);
        assertThat(uso.getTokensDeEntrada()).isEqualTo(1200);
        assertThat(uso.getTokensDeSaida()).isEqualTo(300);
        assertThat(uso.getCustoEmDolar()).isEqualByComparingTo("0.018");
        assertThat(uso.getLatenciaMs()).isNotNull();
    }

    @Test
    @DisplayName("o texto colado vai ao provedor entre as marcas, aparado, e volta em rascunho")
    void textoViraRascunho() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);

        http.perform(post("/api/importacao/texto").with(autenticador.como(conta))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("texto", "  Café 5,50\nPão de queijo 4,00  "))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itens.length()").value(2));

        assertThat(modelo.pedidos()).singleElement().satisfies(pedido -> {
            assertThat(pedido.jpeg()).isNull();
            assertThat(pedido.mensagem()).endsWith("<<<\nCafé 5,50\nPão de queijo 4,00\n>>>");
        });
        assertThat(conta.comoUsuario(() -> usos.findByDiaOrderByOrdemNoDia(hoje())))
                .extracting(UsoDoModelo::getFuncionalidade).containsExactly(Funcionalidade.CATALOGO_POR_TEXTO);
    }

    @Test
    @DisplayName("o operador recebe 403 nas três rotas, e nada chega ao provedor")
    void operadorRecusado() throws Exception {
        ContaCriada operador = criador.criar("Cafeteria Aurora", SENHA, Perfil.OPERADOR, true);
        RequestPostProcessor comoOperador = autenticador.como(operador);

        http.perform(multipart("/api/importacao/foto").file(foto(JPEG)).with(comoOperador))
                .andExpect(status().isForbidden());
        http.perform(post("/api/importacao/texto").with(comoOperador)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"Café 5,00\"}"))
                .andExpect(status().isForbidden());
        http.perform(get("/api/importacao/uso").with(comoOperador))
                .andExpect(status().isForbidden());

        assertThat(modelo.pedidos()).isEmpty();
    }

    @Test
    @DisplayName("entrada inválida recebe 400 em texto de tela, antes do provedor e sem contar no teto")
    void entradaInvalidaNaoConta() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        RequestPostProcessor comoAdmin = autenticador.como(conta);
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10};

        http.perform(multipart("/api/importacao/foto").file(foto(png)).with(comoAdmin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("A foto precisa estar em JPEG."));
        http.perform(multipart("/api/importacao/foto").file(foto(new byte[0])).with(comoAdmin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Escolha uma foto do catálogo."));
        http.perform(post("/api/importacao/texto").with(comoAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Cole o texto do catálogo."));
        http.perform(post("/api/importacao/texto").with(comoAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("texto", "a".repeat(10_001)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "O texto tem 10.001 caracteres; o limite é 10.000. Envie a lista em partes."));
        http.perform(post("/api/importacao/texto").with(comoAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("texto", "a".repeat(10_000)))))
                .andExpect(status().isOk());

        assertThat(modelo.pedidos()).hasSize(1);
        http.perform(get("/api/importacao/uso").with(comoAdmin))
                .andExpect(jsonPath("$.restantesHoje").value(19));
    }

    @Test
    @DisplayName("desligado, a leitura responde 503 em texto de tela, o uso diz desligado e nada é reservado")
    void desligado() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        modelo.desligar();

        http.perform(post("/api/importacao/texto").with(autenticador.como(conta))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"Café 5,00\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("O cadastro por foto ou texto não está disponível"
                        + " neste servidor. Cadastre os itens à mão em Produtos."));
        http.perform(get("/api/importacao/uso").with(autenticador.como(conta)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ligado").value(false))
                .andExpect(jsonPath("$.restantesHoje").value(20));

        assertThat(conta.comoUsuario(() -> usos.countByRecursoAndDia(Recurso.CATALOGO, hoje()))).isZero();
    }

    @Test
    @DisplayName("a Conta só leitura recebe 409 em texto de tela, sem chegar ao provedor nem contar")
    void somenteLeitura() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        criador.deixarSomenteLeitura(conta.contaId());

        http.perform(post("/api/importacao/texto").with(autenticador.como(conta))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"Café 5,00\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("A Conta está só leitura, sem o pagamento do"
                        + " plano, e o cadastro por foto ou texto volta com ele. O cadastro à mão"
                        + " continua em Produtos."));

        assertThat(modelo.pedidos()).isEmpty();
        assertThat(conta.comoUsuario(() -> usos.countByRecursoAndDia(Recurso.CATALOGO, hoje()))).isZero();
    }

    @Test
    @DisplayName("a vigésima primeira leitura do dia recebe 429 com o dia em que volta, sem chegar ao provedor")
    void tetoDoDia() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        for (int envio = 1; envio <= 20; envio++) {
            conta.comoUsuario(() -> leitura.lerTexto("Café 5,00"));
        }
        assertThat(modelo.pedidos()).hasSize(20);

        String amanha = FormatoDeTela.data(hoje().plusDays(1));
        http.perform(post("/api/importacao/texto").with(autenticador.como(conta))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"Café 5,00\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("A Conta já fez os 20 envios de hoje. A leitura"
                        + " por foto ou texto volta amanhã, " + amanha + "."));
        http.perform(get("/api/importacao/uso").with(autenticador.como(conta)))
                .andExpect(jsonPath("$.ligado").value(true))
                .andExpect(jsonPath("$.teto").value(20))
                .andExpect(jsonPath("$.restantesHoje").value(0))
                .andExpect(jsonPath("$.voltaEm").value(hoje().plusDays(1).toString()));

        assertThat(modelo.pedidos()).hasSize(20);
        assertThat(conta.comoUsuario(() -> usos.findByDiaOrderByOrdemNoDia(hoje())))
                .extracting(UsoDoModelo::getOrdemNoDia)
                .containsExactlyElementsOf(IntStream.rangeClosed(1, 20).boxed().toList());
    }

    @Test
    @DisplayName("dois envios com a mesma ordem no dia: o índice recusa o segundo, e a tela pede para tentar de novo")
    void mesmaOrdemNoDia() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        conta.comoUsuario(() -> leitura.lerTexto("Café 5,00"));
        // Uma linha com a ordem 3 faz o papel do pedido simultâneo que contou o mesmo número e gravou
        // antes: este conta dois envios, tenta a ordem 3 e encontra a dela.
        conta.comoUsuario(() -> usos.saveAndFlush(UsoDoModelo.reservar(Funcionalidade.CATALOGO_POR_TEXTO,
                "teste:modelo-falso", hoje(), 3, Instant.now())));

        http.perform(post("/api/importacao/texto").with(autenticador.como(conta))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"Café 5,00\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Outro envio desta Conta começou ao mesmo tempo."
                        + " Espere a leitura dele terminar e tente de novo."));

        assertThat(modelo.pedidos()).as("a colisão não chega ao provedor").hasSize(1);
    }

    @Test
    @DisplayName("a falha do provedor responde 502 em texto de tela, conta no teto e não toca venda, caixa nem produto")
    void falhaDoProvedor() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        RequestPostProcessor comoAdmin = autenticador.como(conta);
        UUID sessao = conta.comoUsuario(() -> caixa.abrir(Money.de("50.00")));
        Map<String, Long> antes = contagens(conta);

        modelo.falhar(FalhaDoModelo.Motivo.TEMPO_ESGOTADO);
        http.perform(multipart("/api/importacao/foto").file(foto(JPEG)).with(comoAdmin))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("A leitura passou de dois minutos e foi"
                        + " interrompida. Nada foi gravado, e o envio contou no limite do dia. Tente com"
                        + " uma foto de menos itens, ou cole o texto."));
        modelo.falhar(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR);
        http.perform(post("/api/importacao/texto").with(comoAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"Café 5,00\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("O serviço de leitura não respondeu. Nada foi"
                        + " gravado, e o envio contou no limite do dia. Tente de novo em alguns"
                        + " minutos, ou cadastre os itens à mão em Produtos."));
        modelo.responder("Aqui está o catálogo: café a cinco reais.");
        http.perform(post("/api/importacao/texto").with(comoAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"texto\": \"Café 5,00\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("A leitura voltou num formato que o sistema não"
                        + " entende. Nada foi gravado, e o envio contou no limite do dia. Tente de novo,"
                        + " com uma foto mais nítida ou com menos itens."));

        assertThat(conta.comoUsuario(() -> usos.findByDiaOrderByOrdemNoDia(hoje())))
                .extracting(UsoDoModelo::getResultado)
                .containsExactly(Resultado.TEMPO_ESGOTADO, Resultado.FALHA_DO_PROVEDOR,
                        Resultado.FORA_DO_SCHEMA);
        http.perform(get("/api/importacao/uso").with(comoAdmin))
                .andExpect(jsonPath("$.restantesHoje").value(17));
        assertThat(contagens(conta)).as("venda, caixa e produto como antes").isEqualTo(antes);
        assertThat(jdbc.queryForObject("SELECT status FROM sessao_caixa WHERE id = ?", String.class,
                sessao)).isEqualTo("ABERTA");
    }

    @Test
    @DisplayName("a leitura não grava produto: o rascunho de dois itens deixa o catálogo como estava")
    void naoGravaProduto() throws Exception {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        RequestPostProcessor comoAdmin = autenticador.como(conta);
        long produtosAntes = contagens(conta).get("produto");

        http.perform(multipart("/api/importacao/foto").file(foto(JPEG)).with(comoAdmin))
                .andExpect(status().isOk());

        assertThat(contagens(conta).get("produto")).isEqualTo(produtosAntes);
    }

    @Test
    @DisplayName("o registro de uso não tem coluna para a foto, o texto, os itens lidos nem quem pediu")
    void registroSemConteudo() {
        Set<String> colunas = jdbc.queryForList("SELECT column_name FROM information_schema.columns"
                + " WHERE table_name = 'uso_do_modelo'", String.class).stream().collect(Collectors.toSet());

        assertThat(colunas).containsExactlyInAnyOrder("id", "conta_id", "recurso", "funcionalidade",
                "modelo", "dia", "ordem_no_dia", "resultado", "itens", "tokens_de_entrada",
                "tokens_de_saida", "custo_em_dolar", "latencia_ms", "criado_em");
    }

    @Test
    @DisplayName("a foto fica na memória: o limiar do multipart não é menor que o limite do arquivo")
    void fotoNaMemoria() {
        assertThat(multipart.getFileSizeThreshold().toBytes())
                .isGreaterThanOrEqualTo(multipart.getMaxFileSize().toBytes());
        assertThat(multipart.getMaxRequestSize().toBytes()).isEqualTo(512 * 1024);
    }

    private static MockMultipartFile foto(byte[] conteudo) {
        return new MockMultipartFile("foto", "catalogo.jpg", MediaType.IMAGE_JPEG_VALUE, conteudo);
    }

    private static LocalDate hoje() {
        return LocalDate.now(FusoDeReferencia.DO_BALCAO);
    }

    /** As linhas da Conta nas tabelas do balcão, pela coluna da Conta, fora do filtro do Hibernate. */
    private Map<String, Long> contagens(ContaCriada conta) {
        return List.of("produto", "venda", "pagamento", "sessao_caixa", "movimento_caixa",
                        "movimento_estoque").stream()
                .collect(Collectors.toMap(tabela -> tabela, tabela -> jdbc.queryForObject(
                        "SELECT count(*) FROM " + tabela + " WHERE conta_id = ?", Long.class,
                        conta.contaId().valor())));
    }
}
