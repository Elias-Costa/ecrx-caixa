package br.com.caixasimples.importacao.application;

import br.com.caixasimples.contas.SituacaoDoPlano;
import br.com.caixasimples.contas.application.PlanoService;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem.FalhaDoModelo;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem.PedidoAoModelo;
import br.com.caixasimples.importacao.application.ModeloDeLinguagem.RespostaDoModelo;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.ForaDoSchemaException;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.Rascunho;
import br.com.caixasimples.importacao.internal.UsoDoModelo;
import br.com.caixasimples.importacao.internal.UsoDoModelo.Funcionalidade;
import br.com.caixasimples.importacao.internal.UsoDoModelo.Resultado;
import br.com.caixasimples.importacao.internal.UsoDoModeloRepository;
import br.com.caixasimples.shared.FormatoDeTela;
import br.com.caixasimples.shared.FusoDeReferencia;
import br.com.caixasimples.shared.UsuarioContext;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Lê o catálogo de uma foto ou de um texto e devolve o rascunho para o administrador revisar.
 *
 * <p><strong>Não grava produto nem guarda a entrada.</strong> A foto e o texto ficam na memória da
 * requisição, vão ao provedor e somem com ela; não passam a log, exceção nem banco. Quem grava os
 * produtos é o aplicativo, depois da revisão, pelo cadastro de sempre.
 *
 * <p><strong>Sem transação em volta da chamada.</strong> A chamada ao provedor leva até dois minutos, e
 * uma transação aberta seguraria uma conexão do banco esse tempo todo. Cada passo que toca o banco abre
 * a sua: a reserva do envio, antes, e o registro do resultado, depois.
 *
 * <p><strong>A ordem das recusas é a do custo.</strong> O que se confere sem gastar nada vem antes da
 * reserva e não conta no teto: o perfil, a entrada, o recurso desligado, a Conta só leitura e o próprio
 * teto. Daí em diante a chamada chega ao provedor e conta, com rascunho ou com falha, porque custa nos
 * dois casos e quem a faz falhar não renova o teto.
 */
@Service
public class LeituraDoCatalogoService {

    private static final Logger log = LoggerFactory.getLogger(LeituraDoCatalogoService.class);

    /** Envios por dia do balcão, por Conta, no teste e no plano pago. */
    public static final int TETO_POR_DIA = 20;

    /** Duas vezes e meia uma lista de cem itens. */
    public static final int TAMANHO_MAXIMO_DO_TEXTO = 10_000;

    private final ModeloDeLinguagem modelo;
    private final UsoDoModeloRepository usos;
    private final PlanoService planos;

    LeituraDoCatalogoService(ModeloDeLinguagem modelo, UsoDoModeloRepository usos,
            PlanoService planos) {
        this.modelo = modelo;
        this.usos = usos;
        this.planos = planos;
    }

    /**
     * @param jpeg a foto já reduzida pelo aplicativo
     * @throws br.com.caixasimples.shared.AcessoNegadoException se quem chama não é ADMIN
     * @throws IllegalArgumentException se a foto falta ou não é JPEG
     */
    public Rascunho lerFoto(byte[] jpeg) {
        UsuarioContext.exigirAdmin();
        if (jpeg == null || jpeg.length == 0) {
            throw new IllegalArgumentException("Escolha uma foto do catálogo.");
        }
        if (!ehJpeg(jpeg)) {
            throw new IllegalArgumentException("A foto precisa estar em JPEG.");
        }
        return ler(Funcionalidade.CATALOGO_POR_FOTO, new PedidoAoModelo(InstrucaoDaLeitura.INSTRUCAO,
                InstrucaoDaLeitura.ESQUEMA_JSON, InstrucaoDaLeitura.TOKENS_DE_SAIDA,
                InstrucaoDaLeitura.PEDIDO_DA_FOTO, jpeg));
    }

    /**
     * @param texto a mensagem ou a lista colada
     * @throws br.com.caixasimples.shared.AcessoNegadoException se quem chama não é ADMIN
     * @throws IllegalArgumentException se o texto está em branco ou passa do limite
     */
    public Rascunho lerTexto(String texto) {
        UsuarioContext.exigirAdmin();
        String aparado = texto == null ? "" : texto.trim();
        if (aparado.isEmpty()) {
            throw new IllegalArgumentException("Cole o texto do catálogo.");
        }
        if (aparado.length() > TAMANHO_MAXIMO_DO_TEXTO) {
            throw new IllegalArgumentException("O texto tem "
                    + FormatoDeTela.quantidade(BigDecimal.valueOf(aparado.length()))
                    + " caracteres; o limite é "
                    + FormatoDeTela.quantidade(BigDecimal.valueOf(TAMANHO_MAXIMO_DO_TEXTO))
                    + ". Envie a lista em partes.");
        }
        return ler(Funcionalidade.CATALOGO_POR_TEXTO, new PedidoAoModelo(InstrucaoDaLeitura.INSTRUCAO,
                InstrucaoDaLeitura.ESQUEMA_JSON, InstrucaoDaLeitura.TOKENS_DE_SAIDA,
                InstrucaoDaLeitura.pedidoDoTexto(aparado), null));
    }

    /**
     * Se o recurso está ligado neste servidor e quantos envios ainda cabem hoje, para a tela decidir se
     * mostra o botão e dizer quanto falta.
     *
     * @throws br.com.caixasimples.shared.AcessoNegadoException se quem chama não é ADMIN
     */
    public UsoDeHoje consultarUso() {
        UsuarioContext.exigirAdmin();
        LocalDate hoje = hoje();
        long feitos = usos.countByDia(hoje);
        return new UsoDeHoje(modelo.ligado(), TETO_POR_DIA,
                (int) Math.max(0, TETO_POR_DIA - feitos), hoje.plusDays(1));
    }

    private Rascunho ler(Funcionalidade funcionalidade, PedidoAoModelo pedido) {
        if (!modelo.ligado()) {
            throw new LeituraDesligadaException();
        }
        if (planos.consultar().situacao() == SituacaoDoPlano.SOMENTE_LEITURA) {
            throw new IllegalStateException("A Conta está só leitura, sem o pagamento do plano, e o"
                    + " cadastro por foto ou texto volta com ele. O cadastro à mão continua em"
                    + " Produtos.");
        }
        UsoDoModelo uso = reservar(funcionalidade);

        long inicio = System.nanoTime();
        RespostaDoModelo resposta;
        try {
            resposta = modelo.ler(pedido);
        } catch (FalhaDoModelo falha) {
            Resultado resultado = falha.motivo() == FalhaDoModelo.Motivo.TEMPO_ESGOTADO
                    ? Resultado.TEMPO_ESGOTADO : Resultado.FALHA_DO_PROVEDOR;
            registrar(uso, resultado, null, null, milissegundosDesde(inicio));
            // O diagnóstico do adaptador não leva o conteúdo enviado.
            log.warn("leitura do catalogo falhou: modelo {}, resultado {}, diagnostico {}",
                    modelo.nome(), resultado, falha.getMessage());
            throw new LeituraFalhouException(resultado);
        }
        int latencia = milissegundosDesde(inicio);

        Rascunho rascunho;
        try {
            rascunho = ValidacaoDoRascunho.validar(resposta.json());
        } catch (ForaDoSchemaException fora) {
            registrar(uso, Resultado.FORA_DO_SCHEMA, null, resposta, latencia);
            log.warn("leitura do catalogo fora do schema: modelo {}, diagnostico {}", modelo.nome(),
                    fora.getMessage());
            throw new LeituraFalhouException(Resultado.FORA_DO_SCHEMA);
        }
        registrar(uso, Resultado.RASCUNHO, rascunho.itens().size(), resposta, latencia);
        log.info("leitura do catalogo: modelo {}, {} itens, tokens {} e {}, {} ms", modelo.nome(),
                rascunho.itens().size(), resposta.tokensDeEntrada(), resposta.tokensDeSaida(),
                latencia);
        return rascunho;
    }

    /**
     * Reserva o envio antes da chamada, numa transação própria, a do repositório. A contagem e a linha
     * nova não ficam na mesma transação, e não precisam: quem guarda o teto contra pedidos simultâneos é
     * o índice único da ordem no dia, que recusa a segunda linha com a mesma ordem.
     */
    private UsoDoModelo reservar(Funcionalidade funcionalidade) {
        LocalDate hoje = hoje();
        long feitos = usos.countByDia(hoje);
        if (feitos >= TETO_POR_DIA) {
            throw new TetoDeEnviosException(TETO_POR_DIA, hoje.plusDays(1));
        }
        UsoDoModelo uso = UsoDoModelo.reservar(funcionalidade, modelo.nome(), hoje,
                (int) feitos + 1, Instant.now());
        try {
            return usos.saveAndFlush(uso);
        } catch (DataIntegrityViolationException mesmaOrdem) {
            throw new IllegalStateException("Outro envio desta Conta começou ao mesmo tempo. Espere a"
                    + " leitura dele terminar e tente de novo.");
        }
    }

    private void registrar(UsoDoModelo uso, Resultado resultado, Integer itens,
            RespostaDoModelo resposta, int latencia) {
        Integer entrada = resposta == null ? null : resposta.tokensDeEntrada();
        Integer saida = resposta == null ? null : resposta.tokensDeSaida();
        BigDecimal custo = entrada == null || saida == null ? null : modelo.custoEmDolar(entrada, saida);
        uso.registrar(resultado, itens, entrada, saida, custo, latencia);
        usos.save(uso);
    }

    private static int milissegundosDesde(long inicio) {
        return (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - inicio) / 1_000_000);
    }

    private static LocalDate hoje() {
        return LocalDate.now(FusoDeReferencia.DO_BALCAO);
    }

    /**
     * Os três primeiros bytes de todo JPEG. O aplicativo sempre manda JPEG; a foto que chega por outro
     * caminho pode ser outra coisa, e o provedor recebe só o formato que o pedido declara.
     */
    private static boolean ehJpeg(byte[] foto) {
        return foto.length >= 3 && (foto[0] & 0xFF) == 0xFF && (foto[1] & 0xFF) == 0xD8
                && (foto[2] & 0xFF) == 0xFF;
    }

    /**
     * O que a tela precisa saber antes de oferecer a leitura.
     *
     * @param ligado        se há provedor configurado neste servidor
     * @param restantesHoje quantos envios ainda cabem no dia do balcão
     * @param voltaEm       o dia em que o teto recomeça
     */
    public record UsoDeHoje(boolean ligado, int teto, int restantesHoje, LocalDate voltaEm) {
    }

    /** O servidor não tem provedor configurado. */
    public static class LeituraDesligadaException extends RuntimeException {

        LeituraDesligadaException() {
            super("O cadastro por foto ou texto não está disponível neste servidor. Cadastre os itens"
                    + " à mão em Produtos.");
        }
    }

    /** A Conta já fez todos os envios do dia. */
    public static class TetoDeEnviosException extends RuntimeException {

        TetoDeEnviosException(int teto, LocalDate voltaEm) {
            super("A Conta já fez os " + teto + " envios de hoje. A leitura por foto ou texto volta"
                    + " amanhã, " + FormatoDeTela.data(voltaEm) + ".");
        }
    }

    /** A chamada chegou ao provedor e não trouxe rascunho; o envio contou no teto. */
    public static class LeituraFalhouException extends RuntimeException {

        LeituraFalhouException(Resultado resultado) {
            super(switch (resultado) {
                case TEMPO_ESGOTADO -> "A leitura passou de dois minutos e foi interrompida. Nada foi"
                        + " gravado, e o envio contou no limite do dia. Tente com uma foto de menos"
                        + " itens, ou cole o texto.";
                case FORA_DO_SCHEMA -> "A leitura voltou num formato que o sistema não entende. Nada"
                        + " foi gravado, e o envio contou no limite do dia. Tente de novo, com uma foto"
                        + " mais nítida ou com menos itens.";
                default -> "O serviço de leitura não respondeu. Nada foi gravado, e o envio contou no"
                        + " limite do dia. Tente de novo em alguns minutos, ou cadastre os itens à mão"
                        + " em Produtos.";
            });
        }
    }
}
