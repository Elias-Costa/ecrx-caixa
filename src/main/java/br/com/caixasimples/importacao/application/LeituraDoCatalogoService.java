package br.com.caixasimples.importacao.application;

import br.com.caixasimples.contas.SituacaoDoPlano;
import br.com.caixasimples.contas.application.PlanoService;
import br.com.caixasimples.ia.application.Funcionalidade;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.FalhaDoModelo;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.PedidoAoModelo;
import br.com.caixasimples.ia.application.Recurso;
import br.com.caixasimples.ia.application.UsoDoModeloService;
import br.com.caixasimples.ia.application.UsoDoModeloService.Chamada;
import br.com.caixasimples.ia.application.UsoDoModeloService.TetoDoDiaException;
import br.com.caixasimples.ia.application.UsoDoModeloService.UsoDeHoje;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.ForaDoSchemaException;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.Rascunho;
import br.com.caixasimples.shared.FormatoDeTela;
import br.com.caixasimples.shared.UsuarioContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.stereotype.Service;

/**
 * Lê o catálogo de uma foto ou de um texto e devolve o rascunho para o administrador revisar.
 *
 * <p><strong>Não grava produto nem guarda a entrada.</strong> A foto e o texto ficam na memória da
 * requisição, vão ao provedor e somem com ela; não passam a log, exceção nem banco. Quem grava os
 * produtos é o aplicativo, depois da revisão, pelo cadastro de sempre.
 *
 * <p>A reserva no teto do catálogo, a chamada e o registro de uso ficam na base de IA, sem transação
 * em volta da chamada; aqui ficam a instrução, a conferência do rascunho e o texto de cada recusa.
 *
 * <p><strong>A ordem das recusas é a do custo.</strong> O que se confere sem gastar nada vem antes da
 * reserva e não conta no teto: o perfil, a entrada, o recurso desligado, a Conta só leitura e o próprio
 * teto. Daí em diante a chamada chega ao provedor e conta, com rascunho ou com falha, porque custa nos
 * dois casos e quem a faz falhar não renova o teto.
 */
@Service
public class LeituraDoCatalogoService {

    /** Duas vezes e meia uma lista de cem itens. */
    public static final int TAMANHO_MAXIMO_DO_TEXTO = 10_000;

    private final UsoDoModeloService usos;
    private final PlanoService planos;

    LeituraDoCatalogoService(UsoDoModeloService usos, PlanoService planos) {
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
        return usos.consultar(Recurso.CATALOGO);
    }

    private Rascunho ler(Funcionalidade funcionalidade, PedidoAoModelo pedido) {
        if (!usos.ligado()) {
            throw new LeituraDesligadaException();
        }
        if (planos.consultar().situacao() == SituacaoDoPlano.SOMENTE_LEITURA) {
            throw new IllegalStateException("A Conta está só leitura, sem o pagamento do plano, e o"
                    + " cadastro por foto ou texto volta com ele. O cadastro à mão continua em"
                    + " Produtos.");
        }
        Chamada chamada;
        try {
            chamada = usos.chamar(funcionalidade, pedido);
        } catch (TetoDoDiaException teto) {
            throw new TetoDeEnviosException(teto.teto(), teto.voltaEm());
        } catch (FalhaDoModelo falha) {
            throw new LeituraFalhouException(falha.motivo() == FalhaDoModelo.Motivo.TEMPO_ESGOTADO
                    ? Falha.TEMPO_ESGOTADO : Falha.PROVEDOR);
        }

        Rascunho rascunho;
        try {
            rascunho = ValidacaoDoRascunho.validar(chamada.resposta().json());
        } catch (ForaDoSchemaException fora) {
            usos.registrarForaDoSchema(chamada, fora.getMessage());
            throw new LeituraFalhouException(Falha.FORA_DO_SCHEMA);
        }
        usos.registrarRascunho(chamada, rascunho.itens().size());
        return rascunho;
    }

    /**
     * Os três primeiros bytes de todo JPEG. O aplicativo sempre manda JPEG; a foto que chega por outro
     * caminho pode ser outra coisa, e o provedor recebe só o formato que o pedido declara.
     */
    private static boolean ehJpeg(byte[] foto) {
        return foto.length >= 3 && (foto[0] & 0xFF) == 0xFF && (foto[1] & 0xFF) == 0xD8
                && (foto[2] & 0xFF) == 0xFF;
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

    /** Por que a chamada que chegou ao provedor não trouxe rascunho. */
    enum Falha { TEMPO_ESGOTADO, PROVEDOR, FORA_DO_SCHEMA }

    /** A chamada chegou ao provedor e não trouxe rascunho; o envio contou no teto. */
    public static class LeituraFalhouException extends RuntimeException {

        LeituraFalhouException(Falha falha) {
            super(switch (falha) {
                case TEMPO_ESGOTADO -> "A leitura passou de dois minutos e foi interrompida. Nada foi"
                        + " gravado, e o envio contou no limite do dia. Tente com uma foto de menos"
                        + " itens, ou cole o texto.";
                case FORA_DO_SCHEMA -> "A leitura voltou num formato que o sistema não entende. Nada"
                        + " foi gravado, e o envio contou no limite do dia. Tente de novo, com uma foto"
                        + " mais nítida ou com menos itens.";
                case PROVEDOR -> "O serviço de leitura não respondeu. Nada foi gravado, e o envio"
                        + " contou no limite do dia. Tente de novo em alguns minutos, ou cadastre os"
                        + " itens à mão em Produtos.";
            });
        }
    }
}
