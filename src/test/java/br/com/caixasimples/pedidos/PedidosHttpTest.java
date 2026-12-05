package br.com.caixasimples.pedidos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import br.com.caixasimples.ia.application.ModeloDeLinguagem.PedidoAoModelo;
import br.com.caixasimples.ia.application.Recurso;
import br.com.caixasimples.ia.internal.UsoDoModelo;
import br.com.caixasimples.ia.internal.UsoDoModelo.Resultado;
import br.com.caixasimples.ia.internal.UsoDoModeloRepository;
import br.com.caixasimples.importacao.application.LeituraDoCatalogoService;
import br.com.caixasimples.importacao.application.LeituraDoCatalogoService.TetoDeEnviosException;
import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import br.com.caixasimples.pedidos.application.LeituraDoPedidoService;
import br.com.caixasimples.pedidos.application.LeituraDoPedidoService.TetoDeLeiturasException;
import br.com.caixasimples.shared.FormatoDeTela;
import br.com.caixasimples.shared.FusoDeReferencia;
import br.com.caixasimples.shared.Money;
import br.com.caixasimples.shared.Perfil;
import br.com.caixasimples.shared.TenantContext;
import br.com.caixasimples.shared.UsuarioContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/**
 * A leitura do pedido pela rota, com o provedor falso: o rascunho, o contato que não sai, as recusas
 * antes do provedor, o teto próprio do dia, a falha do provedor e o que nunca é criado.
 */
class PedidosHttpTest extends TesteDeIntegracao {

    private static final String SENHA = "uma senha longa de teste";

    private static final List<ItemDoCatalogo> CATALOGO = List.of(
            new ItemDoCatalogo("X-Bacon", "un"),
            new ItemDoCatalogo("Queijo minas", "kg"),
            new ItemDoCatalogo("Refrigerante lata", null));

    /** O rascunho que o modelo falso devolve: dois itens do catálogo e um que ele não tem. */
    private static final String RASCUNHO = """
            {"itens": [
              {"item": 1, "quantidade": 2, "trecho": "2 xbacon sem cebola"},
              {"item": 2, "quantidade": 0.3, "trecho": "300g de queijo"}
            ], "naoAchados": [{"trecho": "1 pastel de palmito"}]}
            """;

    private static final String PEDIDO = """
            Oi, aqui é a Joana, (11) 99999-8888, joana.souza@exemplo.com.br
            quero 2 xbacon sem cebola, 300g de queijo e 1 pastel de palmito
            Rua das Flores, 12""";

    @Autowired private MockMvc http;
    @Autowired private ObjectMapper json;
    @Autowired private CriadorDeContaDeTeste criador;
    @Autowired private AutenticadorDeTeste autenticador;
    @Autowired private ModeloDeLinguagemDeTeste modelo;
    @Autowired private UsoDoModeloRepository usos;
    @Autowired private LeituraDoPedidoService leitura;
    @Autowired private LeituraDoCatalogoService catalogo;
    @Autowired private SessaoCaixaService caixa;
    @Autowired private JdbcTemplate jdbc;

    @AfterEach
    void restaurar() {
        modelo.restaurar();
        TenantContext.limpar();
        UsuarioContext.limpar();
    }

    @Test
    @DisplayName("o operador lê o pedido: o rascunho volta com posição, quantidade e trecho, e nada é criado")
    void operadorLePedido() throws Exception {
        ContaCriada operador = criador.criar("Lanchonete Aurora", SENHA, Perfil.OPERADOR, true);
        operador.comoUsuario(() -> caixa.abrir(Money.de("50.00")));
        Map<String, Long> antes = contagens(operador);
        modelo.responder(RASCUNHO);

        ler(autenticador.como(operador), PEDIDO, CATALOGO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itens.length()").value(2))
                .andExpect(jsonPath("$.itens[0].posicao").value(1))
                .andExpect(jsonPath("$.itens[0].quantidade").value(2))
                .andExpect(jsonPath("$.itens[0].trecho").value("2 xbacon sem cebola"))
                .andExpect(jsonPath("$.itens[0].pendencias.length()").value(0))
                // A abreviação colada não começa como nenhuma palavra do nome: o item vem com o aviso.
                .andExpect(jsonPath("$.itens[0].avisos.length()").value(1))
                .andExpect(jsonPath("$.itens[0].avisos[0]").value("O trecho não se parece com o nome do item."))
                .andExpect(jsonPath("$.itens[1].posicao").value(2))
                .andExpect(jsonPath("$.itens[1].quantidade").value(0.3))
                .andExpect(jsonPath("$.itens[1].trecho").value("300g de queijo"))
                .andExpect(jsonPath("$.itens[1].pendencias.length()").value(0))
                .andExpect(jsonPath("$.itens[1].avisos.length()").value(0))
                .andExpect(jsonPath("$.naoAchados[0].trecho").value("1 pastel de palmito"))
                .andExpect(jsonPath("$.limiteAtingido").value(false));
        http.perform(get("/api/pedidos/uso").with(autenticador.como(operador)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ligado").value(true))
                .andExpect(jsonPath("$.teto").value(50))
                .andExpect(jsonPath("$.restantesHoje").value(49));

        UsoDoModelo uso = operador.comoUsuario(() -> usos.findByRecursoAndDiaOrderByOrdemNoDia(
                Recurso.PEDIDO, hoje())).getFirst();
        assertThat(uso.getRecurso()).isEqualTo(Recurso.PEDIDO);
        assertThat(uso.getFuncionalidade()).isEqualTo(Funcionalidade.PEDIDO_POR_TEXTO);
        assertThat(uso.getOrdemNoDia()).isEqualTo(1);
        assertThat(uso.getResultado()).isEqualTo(Resultado.RASCUNHO);
        assertThat(uso.getItens()).as("os itens casados, sem os não achados").isEqualTo(2);
        assertThat(uso.getTokensDeEntrada()).isEqualTo(1200);
        assertThat(contagens(operador)).as("a leitura não cria venda nem mexe no caixa").isEqualTo(antes);
    }

    @Test
    @DisplayName("o telefone e o e-mail não chegam ao provedor; o catálogo vai numerado, com a unidade")
    void contatoNaoChegaAoProvedor() throws Exception {
        ContaCriada conta = criador.criar("Lanchonete Aurora", SENHA);
        modelo.responder(RASCUNHO);

        ler(autenticador.como(conta), PEDIDO, CATALOGO).andExpect(status().isOk());

        PedidoAoModelo enviado = modelo.pedidos().getFirst();
        assertThat(enviado.jpeg()).isNull();
        assertThat(enviado.mensagem())
                .doesNotContain("99999", "8888", "joana.souza", "exemplo.com.br")
                .contains("[telefone]", "[e-mail]", "quero 2 xbacon sem cebola")
                .startsWith("Catálogo:\n1. X-Bacon (un)\n2. Queijo minas (kg)\n3. Refrigerante lata\n")
                .endsWith("<<<\nOi, aqui é a Joana, [telefone], [e-mail]\nquero 2 xbacon sem cebola, 300g"
                        + " de queijo e 1 pastel de palmito\nRua das Flores, 12\n>>>");
    }

    @Test
    @DisplayName("entrada inválida recebe 400 em texto de tela, antes do provedor e sem contar no teto")
    void entradaInvalidaNaoConta() throws Exception {
        ContaCriada conta = criador.criar("Lanchonete Aurora", SENHA);
        RequestPostProcessor como = autenticador.como(conta);
        modelo.responder(RASCUNHO);

        ler(como, "   ", CATALOGO).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Cole o texto do pedido."));
        ler(como, "a".repeat(2_001), CATALOGO).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "O texto tem 2.001 caracteres; o limite é 2.000. Cole só a parte do pedido."));
        ler(como, "2 xbacon", List.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Cadastre os itens em Produtos antes de ler um pedido."));
        http.perform(post("/api/pedidos/texto").with(como).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"texto\": \"2 xbacon\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Cadastre os itens em Produtos antes de ler um pedido."));
        ler(como, "2 xbacon", catalogoDe(301)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("O catálogo enviado tem 301 itens; o limite é 300."));
        ler(como, "2 xbacon", List.of(new ItemDoCatalogo("X-Bacon", "un"), new ItemDoCatalogo(" ", "un")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("O item 2 do catálogo enviado está sem nome."));
        ler(como, "2 xbacon", List.of(new ItemDoCatalogo("N".repeat(121), "un")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "O nome do item 1 do catálogo enviado tem mais de 120 caracteres."));
        ler(como, "2 xbacon", List.of(new ItemDoCatalogo("X-Bacon", "U".repeat(61))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "A unidade do item 1 do catálogo enviado tem mais de 60 caracteres."));
        assertThat(modelo.pedidos()).isEmpty();

        ler(como, "a".repeat(2_000), catalogoDe(300)).andExpect(status().isOk());
        ler(como, "2 xbacon", List.of(new ItemDoCatalogo("N".repeat(120), "U".repeat(60))))
                .andExpect(status().isOk());

        assertThat(modelo.pedidos()).hasSize(2);
        http.perform(get("/api/pedidos/uso").with(como)).andExpect(jsonPath("$.restantesHoje").value(48));
    }

    @Test
    @DisplayName("desligado, a leitura responde 503 em texto de tela, o uso diz desligado e nada é reservado")
    void desligado() throws Exception {
        ContaCriada conta = criador.criar("Lanchonete Aurora", SENHA, Perfil.OPERADOR, true);
        modelo.desligar();

        ler(autenticador.como(conta), "2 xbacon", CATALOGO)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("A leitura do pedido não está disponível neste"
                        + " servidor. Lance os itens à mão no Vender."));
        http.perform(get("/api/pedidos/uso").with(autenticador.como(conta)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ligado").value(false))
                .andExpect(jsonPath("$.restantesHoje").value(50));

        assertThat(conta.comoUsuario(() -> usos.countByRecursoAndDia(Recurso.PEDIDO, hoje()))).isZero();
    }

    @Test
    @DisplayName("a Conta só leitura recebe 409 em texto de tela, sem chegar ao provedor nem contar")
    void somenteLeitura() throws Exception {
        ContaCriada conta = criador.criar("Lanchonete Aurora", SENHA, Perfil.OPERADOR, true);
        criador.deixarSomenteLeitura(conta.contaId());

        ler(autenticador.como(conta), "2 xbacon", CATALOGO)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("A Conta está só leitura, sem o pagamento do plano,"
                        + " e a leitura do pedido volta com ele."));

        assertThat(modelo.pedidos()).isEmpty();
        assertThat(conta.comoUsuario(() -> usos.countByRecursoAndDia(Recurso.PEDIDO, hoje()))).isZero();
    }

    @Test
    @DisplayName("a quinquagésima primeira leitura do dia recebe 429 com o dia em que volta, e os 20 envios do catálogo continuam inteiros")
    void tetoDoDiaSeparadoDoCatalogo() throws Exception {
        ContaCriada conta = criador.criar("Lanchonete Aurora", SENHA);
        modelo.responder(RASCUNHO);
        for (int leituraDoDia = 1; leituraDoDia <= 50; leituraDoDia++) {
            conta.comoUsuario(() -> leitura.lerTexto("2 xbacon", CATALOGO));
        }

        assertThatExceptionOfType(TetoDeLeiturasException.class)
                .isThrownBy(() -> conta.comoUsuario(() -> leitura.lerTexto("2 xbacon", CATALOGO)));
        String amanha = FormatoDeTela.data(hoje().plusDays(1));
        ler(autenticador.como(conta), "2 xbacon", CATALOGO)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("A Conta já fez as 50 leituras de pedido de hoje."
                        + " A leitura volta amanhã, " + amanha + "."));
        http.perform(get("/api/pedidos/uso").with(autenticador.como(conta)))
                .andExpect(jsonPath("$.teto").value(50))
                .andExpect(jsonPath("$.restantesHoje").value(0))
                .andExpect(jsonPath("$.voltaEm").value(hoje().plusDays(1).toString()));
        assertThat(modelo.pedidos()).hasSize(50);
        assertThat(conta.comoUsuario(() -> usos.findByRecursoAndDiaOrderByOrdemNoDia(Recurso.PEDIDO,
                hoje()))).extracting(UsoDoModelo::getOrdemNoDia)
                .containsExactlyElementsOf(IntStream.rangeClosed(1, 50).boxed().toList());

        http.perform(get("/api/importacao/uso").with(autenticador.como(conta)))
                .andExpect(jsonPath("$.teto").value(20))
                .andExpect(jsonPath("$.restantesHoje").value(20));
        conta.comoUsuario(() -> catalogo.lerTexto("Café 5,00"));
        assertThat(conta.comoUsuario(() -> usos.findByRecursoAndDiaOrderByOrdemNoDia(Recurso.CATALOGO,
                hoje()))).singleElement()
                .satisfies(uso -> assertThat(uso.getOrdemNoDia())
                        .as("a ordem do catálogo começa em 1, ao lado das cinquenta do pedido")
                        .isEqualTo(1));
    }

    @Test
    @DisplayName("os 20 envios do catálogo batidos não tiram nenhuma leitura de pedido")
    void catalogoBatidoNaoAlcancaOPedido() throws Exception {
        ContaCriada conta = criador.criar("Lanchonete Aurora", SENHA);
        for (int envio = 1; envio <= 20; envio++) {
            conta.comoUsuario(() -> catalogo.lerTexto("Café 5,00"));
        }
        assertThatExceptionOfType(TetoDeEnviosException.class)
                .isThrownBy(() -> conta.comoUsuario(() -> catalogo.lerTexto("Café 5,00")));

        http.perform(get("/api/pedidos/uso").with(autenticador.como(conta)))
                .andExpect(jsonPath("$.restantesHoje").value(50));
        modelo.responder(RASCUNHO);
        ler(autenticador.como(conta), "2 xbacon", CATALOGO).andExpect(status().isOk());

        assertThat(conta.comoUsuario(() -> usos.findByRecursoAndDiaOrderByOrdemNoDia(Recurso.PEDIDO,
                hoje()))).singleElement()
                .satisfies(uso -> assertThat(uso.getOrdemNoDia()).isEqualTo(1));
    }

    @Test
    @DisplayName("a falha do provedor responde 502 em texto de tela, conta no teto e não toca venda nem caixa")
    void falhaDoProvedor() throws Exception {
        ContaCriada conta = criador.criar("Lanchonete Aurora", SENHA, Perfil.OPERADOR, true);
        RequestPostProcessor como = autenticador.como(conta);
        UUID sessao = conta.comoUsuario(() -> caixa.abrir(Money.de("50.00")));
        Map<String, Long> antes = contagens(conta);

        modelo.falhar(FalhaDoModelo.Motivo.TEMPO_ESGOTADO);
        ler(como, "2 xbacon", CATALOGO)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("A leitura passou de dois minutos e foi"
                        + " interrompida. Nada foi criado, e a leitura contou no limite do dia. Tente de"
                        + " novo, ou lance os itens à mão no Vender."));
        modelo.falhar(FalhaDoModelo.Motivo.FALHA_DO_PROVEDOR);
        ler(como, "2 xbacon", CATALOGO)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("O serviço de leitura não respondeu. Nada foi"
                        + " criado, e a leitura contou no limite do dia. Tente de novo em alguns minutos,"
                        + " ou lance os itens à mão no Vender."));
        modelo.responder("Pedido: dois x-bacon.");
        ler(como, "2 xbacon", CATALOGO)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("A leitura voltou num formato que o sistema não"
                        + " entende. Nada foi criado, e a leitura contou no limite do dia. Tente de novo,"
                        + " ou lance os itens à mão no Vender."));

        assertThat(conta.comoUsuario(() -> usos.findByRecursoAndDiaOrderByOrdemNoDia(Recurso.PEDIDO,
                hoje()))).extracting(UsoDoModelo::getResultado)
                .containsExactly(Resultado.TEMPO_ESGOTADO, Resultado.FALHA_DO_PROVEDOR,
                        Resultado.FORA_DO_SCHEMA);
        http.perform(get("/api/pedidos/uso").with(como)).andExpect(jsonPath("$.restantesHoje").value(47));
        assertThat(contagens(conta)).as("venda e caixa como antes").isEqualTo(antes);
        assertThat(jdbc.queryForObject("SELECT status FROM sessao_caixa WHERE id = ?", String.class,
                sessao)).isEqualTo("ABERTA");
    }

    private ResultActions ler(RequestPostProcessor como, String texto, List<ItemDoCatalogo> itens)
            throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("texto", texto);
        corpo.put("catalogo", itens);
        return http.perform(post("/api/pedidos/texto").with(como).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(corpo)));
    }

    private static List<ItemDoCatalogo> catalogoDe(int quantos) {
        List<ItemDoCatalogo> itens = new ArrayList<>();
        for (int item = 1; item <= quantos; item++) {
            itens.add(new ItemDoCatalogo("Item " + item, "un"));
        }
        return itens;
    }

    private static LocalDate hoje() {
        return LocalDate.now(FusoDeReferencia.DO_BALCAO);
    }

    /** As linhas da Conta nas tabelas do balcão, pela coluna da Conta, fora do filtro do Hibernate. */
    private Map<String, Long> contagens(ContaCriada conta) {
        return List.of("produto", "venda", "item_venda", "pagamento", "sessao_caixa", "movimento_caixa",
                        "movimento_estoque", "operacao_sincronizada").stream()
                .collect(Collectors.toMap(tabela -> tabela, tabela -> jdbc.queryForObject(
                        "SELECT count(*) FROM " + tabela + " WHERE conta_id = ?", Long.class,
                        conta.contaId().valor())));
    }
}
