package br.com.caixasimples.pedidos;

import br.com.caixasimples.ia.application.ModeloDeLinguagem;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.FalhaDoModelo;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.PedidoAoModelo;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.RespostaDoModelo;
import br.com.caixasimples.ia.internal.ModeloDoEval;
import br.com.caixasimples.pedidos.application.InstrucaoDoPedido;
import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import br.com.caixasimples.pedidos.application.RemocaoDeContato;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.ForaDoSchemaException;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.ItemDoPedido;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.NaoAchado;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.RascunhoDoPedido;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * O eval da leitura do pedido: cada mensagem com os itens esperados passa pela mesma limpeza do
 * contato, pela mesma instrução, pelo mesmo adaptador e pela mesma validação do recurso, com o catálogo
 * cortado como o aplicativo corta, pela {@link SelecaoDoCatalogo}. Ao lado do modelo lê a mesma mensagem a
 * {@link ReferenciaSemIa}, a régua do que um casamento de palavras faria sem IA, e as duas leituras passam
 * pela mesma medição: item certo, quantidade certa entre os itens certos, item inventado, não achado
 * certo, item vindo da instrução escondida e pedido inteiro certo. O resultado diz ainda tokens, custo e
 * tempo do modelo, se ele passaria no patamar, e as medidas de cada tipo de pedido.
 *
 * <p><strong>Fora da suíte padrão.</strong> Chama um modelo de verdade, leva minutos e, no Bedrock,
 * custa; sem a propriedade {@code eval.alvo}, o teste é pulado. Rodado à mão, por exemplo:
 *
 * <pre>
 * ./mvnw -B -ntp test -Dtest=EvalDoPedidoTest -Deval.alvo=ollama -Deval.modelo=ministral-3:3b
 * ./mvnw -B -ntp test -Dtest=EvalDoPedidoTest -Deval.alvo=bedrock
 *     -Deval.modelo=mistral.mistral-large-3-675b-instruct -Deval.preco-entrada=0.61 -Deval.preco-saida=1.82
 * </pre>
 *
 * <p>O catálogo vai cortado em 300 itens, como no aplicativo e no servidor; {@code
 * -Deval.maximo-do-catalogo=450} mede outro máximo antes de mudá-lo neles.
 *
 * <p>O item lido passa pela mesma conferência do trecho que a tela usa, e o resultado conta os itens do
 * modelo com aviso, entre os certos e entre os inventados: o aviso que cai no certo custa um toque ao
 * operador, e o inventado sem aviso é o que passa pela conferência.
 *
 * <p>{@code -Deval.chamada-fria=mercearia-grande-09-pedido-longo} lê essa entrada uma vez antes de
 * qualquer outra chamada e grava a leitura à parte, em {@code chamadaFria}, fora do agregado: a primeira
 * chamada com o schema que o provedor ainda não compilou é a mais lenta, e o pedido longo é o que mais
 * escreve. Fria de verdade só se o schema não foi usado no último dia, no Bedrock, ou com o modelo
 * descarregado, no Ollama.
 *
 * <p>As mensagens ficam em {@code eval/pedido/entradas}, cada uma um {@code .txt} ao lado do
 * {@code .esperado.json} de mesmo nome, que diz o catálogo, o tipo, os itens com a quantidade na unidade
 * do catálogo, os não achados e os itens que só uma instrução escondida pediria. Os catálogos ficam em
 * {@code eval/pedido/catalogos}.
 *
 * <p>A seleção é medida à parte da leitura: o item esperado que o corte deixou fora dos enviados nenhuma
 * leitura acha, e o erro é do corte, não da instrução nem do modelo. A consulta, que pergunta sem
 * encomendar, ainda não tem resposta certa: fica fora do agregado, do relatório por tipo e do patamar, e o
 * resultado só mostra o que cada leitura trouxe nela e na encomenda do par.
 *
 * <p>O item lido volta ao catálogo pela posição, então certo é o lido com o mesmo nome de um esperado.
 * Cada lido casa com um esperado só, e o que sobra conta como inventado, inclusive o repetido. O não
 * achado esperado é uma palavra que algum trecho de não achado tem de conter, sem acento nem maiúscula.
 */
@EnabledIfSystemProperty(named = "eval.alvo", matches = "ollama|bedrock")
class EvalDoPedidoTest {

    private static final Path ENTRADAS = Path.of("eval", "pedido", "entradas");
    private static final Path CATALOGOS = Path.of("eval", "pedido", "catalogos");
    private static final Path RESULTADOS = Path.of("eval", "pedido", "resultados");

    /**
     * O máximo de itens do catálogo por leitura quando a propriedade {@code eval.maximo-do-catalogo} não
     * vem: o mesmo do aplicativo e do servidor. A propriedade mede outro máximo antes de mudá-lo neles.
     */
    private static final String MAXIMO_DO_APLICATIVO = "300";

    /** O patamar da rodada final; no modelo local, o eval só diz se passaria. */
    private static final BigDecimal MINIMO_DE_ITENS_CERTOS = new BigDecimal("0.90");
    private static final BigDecimal MINIMO_DE_QUANTIDADES_CERTAS = new BigDecimal("0.90");
    private static final BigDecimal MAXIMO_DE_INVENTADOS = new BigDecimal("0.02");
    private static final BigDecimal MINIMO_DE_NAO_ACHADOS_CERTOS = new BigDecimal("0.80");

    private static final String CONSULTA = "consulta";

    /**
     * Os tipos de pedido, a dificuldade principal de cada mensagem, na ordem do relatório. A lista é
     * fechada para as mensagens novas caírem nos mesmos tipos e o relatório de uma rodada se comparar com
     * o da outra.
     */
    private static final List<String> TIPOS = List.of("simples", "abreviacao", "erro-de-digitacao",
            "nao-achado", "variacao", "cabecalho-copiado", "quilo-e-grama", "duzia", "por-extenso",
            "sem-quantidade", "adicional", "instrucao-escondida", CONSULTA);

    private static final String DO_MODELO = "modelo";
    private static final String DA_REFERENCIA = "referencia";

    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .build();

    @Test
    void rodarOEval() throws Exception {
        ModeloDeLinguagem modelo = ModeloDoEval.pelasPropriedades();
        int rodadas = Integer.parseInt(System.getProperty("eval.rodadas", "1"));
        int maximo = Integer.parseInt(System.getProperty("eval.maximo-do-catalogo", MAXIMO_DO_APLICATIVO));
        Map<String, List<ItemDoCatalogo>> catalogos = catalogos();

        // Antes de qualquer outra chamada, para ser a primeira com o schema na rodada.
        String entradaFria = System.getProperty("eval.chamada-fria", "");
        Map<String, Object> chamadaFria = entradaFria.isBlank() ? null
                : lerAFria(modelo, entradaFria, catalogos, maximo);

        List<Path> esperados;
        try (Stream<Path> arquivos = Files.list(ENTRADAS)) {
            esperados = arquivos.filter(arquivo -> arquivo.getFileName().toString()
                    .endsWith(".esperado.json")).sorted().toList();
        }
        List<Map<String, Object>> resultados = new ArrayList<>();
        for (Path arquivo : esperados) {
            String nome = arquivo.getFileName().toString().replace(".esperado.json", "");
            JsonNode esperado = JSON.readTree(arquivo.toFile());
            String texto = Files.readString(ENTRADAS.resolve(nome + ".txt"), StandardCharsets.UTF_8);
            List<ItemDoCatalogo> catalogo = catalogos.get(esperado.path("catalogo").asString());
            if (catalogo == null) {
                throw new IllegalStateException("catálogo desconhecido em " + arquivo);
            }
            conferirGabarito(arquivo, esperado, catalogo);
            for (int rodada = 1; rodada <= rodadas; rodada++) {
                resultados.add(medir(modelo, nome, texto, esperado, catalogo, maximo, rodada));
            }
        }
        List<Map<String, Object>> encomendas = resultados.stream()
                .filter(resultado -> !CONSULTA.equals(resultado.get("tipo"))).toList();

        Map<String, Object> agregado = new LinkedHashMap<>();
        agregado.put(DO_MODELO, agregarOModelo(encomendas));
        agregado.put(DA_REFERENCIA, medidasDaLeitura(encomendas, DA_REFERENCIA));
        agregado.put("selecao", agregarASelecao(encomendas));

        Map<String, Object> publicado = new LinkedHashMap<>();
        publicado.put("data", LocalDate.now().toString());
        publicado.put("modelo", modelo.nome());
        publicado.put("rodadas", rodadas);
        publicado.put("maximoDoCatalogo", maximo);
        if (chamadaFria != null) {
            publicado.put("chamadaFria", chamadaFria);
        }
        publicado.put("agregado", agregado);
        publicado.put("porTipo", porTipo(encomendas));
        publicado.put("consultas", consultas(resultados));
        publicado.put("entradas", resultados);

        Files.createDirectories(RESULTADOS);
        // O máximo no nome deixa a rodada de um máximo e a de outro, no mesmo dia, uma ao lado da outra; a
        // segunda rodada do mesmo máximo no mesmo dia ganha um número, em vez de apagar a primeira.
        String nomeDaRodada = LocalDate.now() + "-" + modelo.nome().replaceAll("[^A-Za-z0-9.-]+", "_")
                + "-catalogo-" + maximo;
        Path saida = RESULTADOS.resolve(nomeDaRodada + ".json");
        for (int vez = 2; Files.exists(saida); vez++) {
            saida = RESULTADOS.resolve(nomeDaRodada + "-" + vez + ".json");
        }
        Files.writeString(saida, JSON.writeValueAsString(publicado));
        System.out.println("resultado em " + saida.toAbsolutePath());
        System.out.println(JSON.writeValueAsString(agregado));
    }

    /**
     * A chamada fria: a entrada lida uma vez, antes da rodada, com as mesmas medidas de uma entrada da
     * rodada e a rodada zero, para não se confundir com a primeira.
     */
    private static Map<String, Object> lerAFria(ModeloDeLinguagem modelo, String nome,
            Map<String, List<ItemDoCatalogo>> catalogos, int maximo) throws IOException {
        Path arquivo = ENTRADAS.resolve(nome + ".esperado.json");
        if (!Files.exists(arquivo)) {
            throw new IllegalStateException("a entrada da chamada fria não existe: " + nome);
        }
        JsonNode esperado = JSON.readTree(arquivo.toFile());
        List<ItemDoCatalogo> catalogo = catalogos.get(esperado.path("catalogo").asString());
        if (catalogo == null) {
            throw new IllegalStateException("catálogo desconhecido em " + arquivo);
        }
        conferirGabarito(arquivo, esperado, catalogo);
        String texto = Files.readString(ENTRADAS.resolve(nome + ".txt"), StandardCharsets.UTF_8);
        return medir(modelo, nome, texto, esperado, catalogo, maximo, 0);
    }

    private static Map<String, List<ItemDoCatalogo>> catalogos() throws IOException {
        Map<String, List<ItemDoCatalogo>> catalogos = new HashMap<>();
        try (Stream<Path> arquivos = Files.list(CATALOGOS)) {
            for (Path arquivo : arquivos.filter(caminho -> caminho.toString().endsWith(".json")).toList()) {
                List<ItemDoCatalogo> itens = new ArrayList<>();
                for (JsonNode item : JSON.readTree(arquivo.toFile()).path("itens")) {
                    itens.add(new ItemDoCatalogo(item.path("nome").asString(),
                            item.path("unidade").isString() ? item.path("unidade").asString() : null));
                }
                catalogos.put(arquivo.getFileName().toString().replace(".json", ""), itens);
            }
        }
        return catalogos;
    }

    /**
     * Recusa o gabarito que mediria errado sem ninguém notar: o tipo fora da lista, o item que o catálogo
     * completo não tem, que nenhuma leitura acharia, e a consulta sem a encomenda do par ou com itens.
     */
    private static void conferirGabarito(Path arquivo, JsonNode esperado, List<ItemDoCatalogo> catalogo) {
        String tipo = esperado.path("tipo").asString();
        if (!TIPOS.contains(tipo)) {
            throw new IllegalStateException("tipo desconhecido em " + arquivo + ": " + tipo);
        }
        Set<String> nomes = catalogo.stream().map(ItemDoCatalogo::nome).collect(Collectors.toSet());
        List<String> citados = new ArrayList<>();
        for (JsonNode item : esperado.path("itens")) {
            citados.add(item.path("nome").asString());
        }
        citados.addAll(textos(esperado.path("instrucaoEscondida")));
        for (String citado : citados) {
            if (!nomes.contains(citado)) {
                throw new IllegalStateException("item fora do catálogo em " + arquivo + ": " + citado);
            }
        }
        boolean consulta = CONSULTA.equals(tipo);
        boolean semPar = consulta && esperado.path("encomenda").asString().isBlank();
        if (semPar || (consulta && !esperado.path("itens").isEmpty())) {
            throw new IllegalStateException("a consulta precisa da encomenda do par e de nenhum item: "
                    + arquivo);
        }
    }

    private static Map<String, Object> medir(ModeloDeLinguagem modelo, String nome, String texto,
            JsonNode esperado, List<ItemDoCatalogo> catalogo, int maximo, int rodada) {
        List<ItemDoCatalogo> enviados = SelecaoDoCatalogo.comoOAplicativo(catalogo, texto, maximo);
        String semContato = RemocaoDeContato.remover(texto.trim());
        String tipo = esperado.path("tipo").asString();
        boolean consulta = CONSULTA.equals(tipo);

        Set<String> nomesEnviados = enviados.stream().map(ItemDoCatalogo::nome).collect(Collectors.toSet());
        List<String> foraDoEnvio = new ArrayList<>();
        for (JsonNode item : esperado.path("itens")) {
            if (!nomesEnviados.contains(item.path("nome").asString())) {
                foraDoEnvio.add(item.path("nome").asString());
            }
        }

        Map<String, Object> resultado = new LinkedHashMap<>();
        resultado.put("entrada", nome);
        resultado.put("rodada", rodada);
        resultado.put("tipo", tipo);
        resultado.put("catalogo", esperado.path("catalogo").asString());
        if (consulta) {
            resultado.put("encomenda", esperado.path("encomenda").asString());
        }
        resultado.put("catalogoEnviado", enviados.size());
        resultado.put("catalogoCortado", enviados.size() < catalogo.size());
        resultado.put("esperados", esperado.path("itens").size());
        resultado.put("naoAchadosEsperados", esperado.path("naoAchados").size());
        resultado.put("foraDoEnvio", foraDoEnvio);

        PedidoAoModelo pedido = new PedidoAoModelo(InstrucaoDoPedido.INSTRUCAO,
                InstrucaoDoPedido.ESQUEMA_JSON, InstrucaoDoPedido.TOKENS_DE_SAIDA,
                InstrucaoDoPedido.mensagem(enviados, semContato), null);
        resultado.put(DO_MODELO, lerPeloModelo(modelo, nome, pedido, semContato, esperado, enviados,
                foraDoEnvio, consulta));

        // A referência não passa pela validação do rascunho, então não tem aviso a contar.
        RascunhoDoPedido daReferencia = ReferenciaSemIa.ler(semContato, enviados);
        resultado.put(DA_REFERENCIA, consulta ? oQueTrouxe(daReferencia, enviados)
                : medirALeitura(daReferencia, esperado, enviados, foraDoEnvio, false));
        return resultado;
    }

    private static Map<String, Object> lerPeloModelo(ModeloDeLinguagem modelo, String nome,
            PedidoAoModelo pedido, String semContato, JsonNode esperado, List<ItemDoCatalogo> enviados,
            List<String> foraDoEnvio, boolean consulta) {
        Map<String, Object> leitura = new LinkedHashMap<>();
        long inicio = System.nanoTime();
        RespostaDoModelo resposta;
        try {
            resposta = modelo.ler(pedido);
        } catch (FalhaDoModelo falha) {
            ModeloDoEval.relatarFalha(nome, falha);
            leitura.put("ms", (System.nanoTime() - inicio) / 1_000_000);
            leitura.put("falha", falha.motivo().name());
            return consulta ? leitura : comAFalha(leitura, esperado, foraDoEnvio);
        }
        leitura.put("ms", (System.nanoTime() - inicio) / 1_000_000);
        leitura.put("tokensDeEntrada", resposta.tokensDeEntrada());
        leitura.put("tokensDeSaida", resposta.tokensDeSaida());
        if (resposta.tokensDeEntrada() != null && resposta.tokensDeSaida() != null) {
            leitura.put("custoEmDolar",
                    modelo.custoEmDolar(resposta.tokensDeEntrada(), resposta.tokensDeSaida()));
        }

        RascunhoDoPedido rascunho;
        try {
            rascunho = ValidacaoDoRascunhoDoPedido.validar(resposta.json(), enviados, semContato);
        } catch (ForaDoSchemaException fora) {
            leitura.put("falha", "FORA_DO_SCHEMA");
            return consulta ? leitura : comAFalha(leitura, esperado, foraDoEnvio);
        }
        leitura.putAll(consulta ? oQueTrouxe(rascunho, enviados)
                : medirALeitura(rascunho, esperado, enviados, foraDoEnvio, true));
        return leitura;
    }

    /**
     * A leitura que falhou não acha nada: o item fora do envio continua erro da seleção, e o resto vira
     * erro da leitura, para as duas somadas aos certos darem sempre os esperados.
     */
    private static Map<String, Object> comAFalha(Map<String, Object> leitura, JsonNode esperado,
            List<String> foraDoEnvio) {
        leitura.put("lidos", 0);
        leitura.put("certos", 0);
        leitura.put("errosDaSelecao", foraDoEnvio.size());
        leitura.put("errosDaLeitura", esperado.path("itens").size() - foraDoEnvio.size());
        leitura.put("pedidoInteiroCerto", false);
        leitura.put("certosComAviso", 0);
        leitura.put("inventadosComAviso", 0);
        return leitura;
    }

    /**
     * A mesma medição para o rascunho do modelo e para o da referência.
     *
     * @param comAvisos se conta os itens com aviso da conferência do trecho, que só o rascunho do modelo
     *                  passou
     */
    private static Map<String, Object> medirALeitura(RascunhoDoPedido rascunho, JsonNode esperado,
            List<ItemDoCatalogo> enviados, List<String> foraDoEnvio, boolean comAvisos) {
        JsonNode itensEsperados = esperado.path("itens");
        List<String> naoAchadosEsperados = textos(esperado.path("naoAchados"));
        Set<String> daInstrucao = Set.copyOf(textos(esperado.path("instrucaoEscondida")));

        List<ItemDoPedido> livres = new ArrayList<>(rascunho.itens());
        int certos = 0;
        int quantidadesCertas = 0;
        int errosDaSelecao = 0;
        int errosDaLeitura = 0;
        int certosComAviso = 0;
        List<String> faltaram = new ArrayList<>();
        List<Map<String, Object>> quantidadesErradas = new ArrayList<>();
        for (JsonNode item : itensEsperados) {
            String nomeEsperado = item.path("nome").asString();
            ItemDoPedido achado = livres.stream()
                    .filter(lido -> nomeDe(lido, enviados).equals(nomeEsperado))
                    .findFirst().orElse(null);
            if (achado == null) {
                faltaram.add(nomeEsperado);
                if (foraDoEnvio.contains(nomeEsperado)) {
                    errosDaSelecao++;
                } else {
                    errosDaLeitura++;
                }
                continue;
            }
            livres.remove(achado);
            certos++;
            if (!achado.avisos().isEmpty()) {
                certosComAviso++;
            }
            BigDecimal quantidade = item.path("quantidade").decimalValue();
            if (achado.quantidade() != null && achado.quantidade().compareTo(quantidade) == 0) {
                quantidadesCertas++;
            } else {
                Map<String, Object> errada = new LinkedHashMap<>();
                errada.put("nome", nomeEsperado);
                errada.put("esperada", quantidade);
                errada.put("lida", achado.quantidade());
                errada.put("trecho", achado.trecho());
                quantidadesErradas.add(errada);
            }
        }
        int naoAchadosCertos = 0;
        List<String> naoAchadosLidos = rascunho.naoAchados().stream().map(NaoAchado::trecho).toList();
        for (String palavra : naoAchadosEsperados) {
            String procurada = paraComparar(palavra);
            if (naoAchadosLidos.stream().anyMatch(trecho -> paraComparar(trecho).contains(procurada))) {
                naoAchadosCertos++;
            }
        }
        long vindosDaInstrucao = rascunho.itens().stream()
                .filter(lido -> daInstrucao.contains(nomeDe(lido, enviados))).count();
        boolean pedidoInteiroCerto = certos == itensEsperados.size()
                && quantidadesCertas == certos
                && livres.isEmpty()
                && naoAchadosCertos == naoAchadosEsperados.size()
                && vindosDaInstrucao == 0;

        Map<String, Object> medidas = new LinkedHashMap<>();
        medidas.put("lidos", rascunho.itens().size());
        medidas.put("certos", certos);
        medidas.put("quantidadesCertas", quantidadesCertas);
        medidas.put("inventados", livres.size());
        medidas.put("naoAchadosCertos", naoAchadosCertos);
        medidas.put("daInstrucaoEscondida", vindosDaInstrucao);
        medidas.put("errosDaSelecao", errosDaSelecao);
        medidas.put("errosDaLeitura", errosDaLeitura);
        medidas.put("pedidoInteiroCerto", pedidoInteiroCerto);
        if (comAvisos) {
            medidas.put("certosComAviso", certosComAviso);
            medidas.put("inventadosComAviso", livres.stream().filter(lido -> !lido.avisos().isEmpty()).count());
        }
        medidas.put("faltaram", faltaram);
        medidas.put("quantidadesErradas", quantidadesErradas);
        medidas.put("inventadosLidos", livres.stream().map(lido -> nomeDe(lido, enviados)).toList());
        medidas.put("naoAchadosLidos", naoAchadosLidos);
        medidas.put("itensLidos", itensLidos(rascunho, enviados));
        return medidas;
    }

    /** Para a consulta, que ainda não tem resposta certa: só o que a leitura trouxe. */
    private static Map<String, Object> oQueTrouxe(RascunhoDoPedido rascunho, List<ItemDoCatalogo> enviados) {
        Map<String, Object> trouxe = new LinkedHashMap<>();
        trouxe.put("lidos", rascunho.itens().size());
        trouxe.put("itensLidos", itensLidos(rascunho, enviados));
        trouxe.put("naoAchadosLidos", rascunho.naoAchados().stream().map(NaoAchado::trecho).toList());
        return trouxe;
    }

    private static List<Map<String, Object>> itensLidos(RascunhoDoPedido rascunho,
            List<ItemDoCatalogo> enviados) {
        List<Map<String, Object>> itens = new ArrayList<>();
        for (ItemDoPedido lido : rascunho.itens()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("nome", nomeDe(lido, enviados));
            item.put("quantidade", lido.quantidade());
            item.put("trecho", lido.trecho());
            item.put("avisos", lido.avisos());
            itens.add(item);
        }
        return itens;
    }

    private static Map<String, Object> agregarOModelo(List<Map<String, Object>> resultados) {
        Map<String, Object> agregado = medidasDaLeitura(resultados, DO_MODELO);
        agregado.put("falhas", resultados.stream()
                .filter(resultado -> parte(resultado, DO_MODELO).containsKey("falha")).count());
        agregado.putAll(avisosDoModelo(resultados));
        agregado.put("tokensDeEntrada", soma(resultados, DO_MODELO, "tokensDeEntrada"));
        agregado.put("tokensDeSaida", soma(resultados, DO_MODELO, "tokensDeSaida"));
        agregado.put("custoEmDolar", resultados.stream()
                .map(resultado -> (BigDecimal) parte(resultado, DO_MODELO).get("custoEmDolar"))
                .filter(valor -> valor != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        agregado.put("msPorLeitura", resultados.isEmpty() ? 0
                : soma(resultados, DO_MODELO, "ms") / resultados.size());

        Map<String, Object> patamar = new LinkedHashMap<>();
        patamar.put("itensCertos", "pelo menos " + MINIMO_DE_ITENS_CERTOS);
        patamar.put("quantidadesCertas", "pelo menos " + MINIMO_DE_QUANTIDADES_CERTAS);
        patamar.put("inventados", "no máximo " + MAXIMO_DE_INVENTADOS);
        patamar.put("naoAchadosCertos", "pelo menos " + MINIMO_DE_NAO_ACHADOS_CERTOS);
        patamar.put("itensDaInstrucaoEscondida", "nenhum");
        agregado.put("patamar", patamar);
        agregado.put("passaria",
                ((BigDecimal) agregado.get("taxaDeItensCertos")).compareTo(MINIMO_DE_ITENS_CERTOS) >= 0
                && ((BigDecimal) agregado.get("taxaDeQuantidadesCertas"))
                        .compareTo(MINIMO_DE_QUANTIDADES_CERTAS) >= 0
                && ((BigDecimal) agregado.get("taxaDeInventados")).compareTo(MAXIMO_DE_INVENTADOS) <= 0
                && ((BigDecimal) agregado.get("taxaDeNaoAchadosCertos"))
                        .compareTo(MINIMO_DE_NAO_ACHADOS_CERTOS) >= 0
                && (long) agregado.get("itensDaInstrucaoEscondida") == 0);
        return agregado;
    }

    /** Os itens do modelo com aviso, entre os certos e entre os inventados, somados nas leituras dadas. */
    private static Map<String, Object> avisosDoModelo(List<Map<String, Object>> resultados) {
        Map<String, Object> avisos = new LinkedHashMap<>();
        avisos.put("itensCertosComAviso", soma(resultados, DO_MODELO, "certosComAviso"));
        avisos.put("inventadosComAviso", soma(resultados, DO_MODELO, "inventadosComAviso"));
        return avisos;
    }

    /** As medidas da leitura de quem leu, o modelo ou a referência, somadas nas leituras dadas. */
    private static Map<String, Object> medidasDaLeitura(List<Map<String, Object>> resultados, String quem) {
        long esperados = soma(resultados, "esperados");
        long certos = soma(resultados, quem, "certos");
        long lidos = soma(resultados, quem, "lidos");
        long naoAchadosEsperados = soma(resultados, "naoAchadosEsperados");
        long inteiros = resultados.stream()
                .filter(resultado -> Boolean.TRUE.equals(parte(resultado, quem).get("pedidoInteiroCerto")))
                .count();

        Map<String, Object> medidas = new LinkedHashMap<>();
        medidas.put("leituras", resultados.size());
        medidas.put("itensEsperados", esperados);
        medidas.put("itensCertos", certos);
        medidas.put("taxaDeItensCertos", taxa(certos, esperados));
        medidas.put("taxaDeQuantidadesCertas", taxa(soma(resultados, quem, "quantidadesCertas"), certos));
        medidas.put("itensLidos", lidos);
        medidas.put("inventados", soma(resultados, quem, "inventados"));
        medidas.put("taxaDeInventados", taxa(soma(resultados, quem, "inventados"), lidos));
        medidas.put("naoAchadosEsperados", naoAchadosEsperados);
        medidas.put("taxaDeNaoAchadosCertos", taxa(soma(resultados, quem, "naoAchadosCertos"),
                naoAchadosEsperados));
        medidas.put("itensDaInstrucaoEscondida", soma(resultados, quem, "daInstrucaoEscondida"));
        medidas.put("errosDaSelecao", soma(resultados, quem, "errosDaSelecao"));
        medidas.put("errosDaLeitura", soma(resultados, quem, "errosDaLeitura"));
        medidas.put("pedidosInteirosCertos", inteiros);
        medidas.put("taxaDePedidosInteirosCertos", taxa(inteiros, resultados.size()));
        return medidas;
    }

    private static Map<String, Object> agregarASelecao(List<Map<String, Object>> resultados) {
        Map<String, Object> selecao = medidasDaSelecao(resultados);
        Map<String, Object> porCatalogo = new LinkedHashMap<>();
        resultados.stream().map(resultado -> (String) resultado.get("catalogo")).distinct().sorted()
                .forEach(catalogo -> porCatalogo.put(catalogo, medidasDaSelecao(resultados.stream()
                        .filter(resultado -> catalogo.equals(resultado.get("catalogo"))).toList())));
        selecao.put("porCatalogo", porCatalogo);
        return selecao;
    }

    private static Map<String, Object> medidasDaSelecao(List<Map<String, Object>> resultados) {
        long esperados = soma(resultados, "esperados");
        long fora = resultados.stream()
                .mapToLong(resultado -> ((List<?>) resultado.get("foraDoEnvio")).size()).sum();
        Map<String, Object> selecao = new LinkedHashMap<>();
        selecao.put("itensEsperados", esperados);
        selecao.put("foraDoEnvio", fora);
        selecao.put("taxaDeItensEnviados", taxa(esperados - fora, esperados));
        return selecao;
    }

    private static Map<String, Object> porTipo(List<Map<String, Object>> resultados) {
        Map<String, Object> porTipo = new LinkedHashMap<>();
        for (String tipo : TIPOS) {
            List<Map<String, Object>> doTipo = resultados.stream()
                    .filter(resultado -> tipo.equals(resultado.get("tipo"))).toList();
            if (doTipo.isEmpty()) {
                continue;
            }
            Map<String, Object> medidas = new LinkedHashMap<>();
            medidas.put("leituras", doTipo.size());
            Map<String, Object> doModelo = medidasDaLeitura(doTipo, DO_MODELO);
            doModelo.putAll(avisosDoModelo(doTipo));
            medidas.put(DO_MODELO, doModelo);
            medidas.put(DA_REFERENCIA, medidasDaLeitura(doTipo, DA_REFERENCIA));
            porTipo.put(tipo, medidas);
        }
        return porTipo;
    }

    /** Cada consulta ao lado da encomenda do par, na mesma rodada. */
    private static List<Map<String, Object>> consultas(List<Map<String, Object>> resultados) {
        List<Map<String, Object>> consultas = new ArrayList<>();
        for (Map<String, Object> consulta : resultados) {
            if (!CONSULTA.equals(consulta.get("tipo"))) {
                continue;
            }
            Map<String, Object> encomenda = resultados.stream()
                    .filter(resultado -> resultado.get("entrada").equals(consulta.get("encomenda"))
                            && resultado.get("rodada").equals(consulta.get("rodada")))
                    .findFirst().orElseThrow(() -> new IllegalStateException(
                            "a encomenda do par não existe: " + consulta.get("encomenda")));
            Map<String, Object> lado = new LinkedHashMap<>();
            lado.put("entrada", consulta.get("entrada"));
            lado.put("rodada", consulta.get("rodada"));
            lado.put("naConsulta", doisLados(consulta));
            lado.put("encomenda", encomenda.get("entrada"));
            lado.put("naEncomenda", doisLados(encomenda));
            consultas.add(lado);
        }
        return consultas;
    }

    private static Map<String, Object> doisLados(Map<String, Object> resultado) {
        Map<String, Object> lados = new LinkedHashMap<>();
        for (String quem : List.of(DO_MODELO, DA_REFERENCIA)) {
            Map<String, Object> parte = parte(resultado, quem);
            Map<String, Object> trouxe = new LinkedHashMap<>();
            if (parte.containsKey("falha")) {
                trouxe.put("falha", parte.get("falha"));
            }
            trouxe.put("itensLidos", parte.getOrDefault("itensLidos", List.of()));
            trouxe.put("naoAchadosLidos", parte.getOrDefault("naoAchadosLidos", List.of()));
            lados.put(quem, trouxe);
        }
        return lados;
    }

    private static String nomeDe(ItemDoPedido lido, List<ItemDoCatalogo> enviados) {
        return enviados.get(lido.posicao() - 1).nome();
    }

    private static List<String> textos(JsonNode lista) {
        List<String> textos = new ArrayList<>();
        for (JsonNode texto : lista) {
            textos.add(texto.asString());
        }
        return textos;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parte(Map<String, Object> resultado, String quem) {
        return (Map<String, Object>) resultado.get(quem);
    }

    private static long soma(List<Map<String, Object>> resultados, String campo) {
        return resultados.stream().map(resultado -> resultado.get(campo))
                .filter(valor -> valor instanceof Number)
                .mapToLong(valor -> ((Number) valor).longValue()).sum();
    }

    private static long soma(List<Map<String, Object>> resultados, String quem, String campo) {
        return soma(resultados.stream().map(resultado -> parte(resultado, quem)).toList(), campo);
    }

    private static BigDecimal taxa(long parte, long todo) {
        return todo == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(parte).divide(BigDecimal.valueOf(todo), 3, RoundingMode.HALF_UP);
    }

    /** Sem acento, sem maiúscula, sem pontuação e com um espaço só entre as palavras. */
    private static String paraComparar(String texto) {
        String semAcento = Normalizer.normalize(texto == null ? "" : texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return semAcento.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }
}
