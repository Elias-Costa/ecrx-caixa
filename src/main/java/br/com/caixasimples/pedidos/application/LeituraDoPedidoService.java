package br.com.caixasimples.pedidos.application;

import br.com.caixasimples.contas.application.ContaService;
import br.com.caixasimples.contas.application.ContaSomenteLeituraException;
import br.com.caixasimples.ia.application.Funcionalidade;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.FalhaDoModelo;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.PedidoAoModelo;
import br.com.caixasimples.ia.application.Recurso;
import br.com.caixasimples.ia.application.UsoDoModeloService;
import br.com.caixasimples.ia.application.UsoDoModeloService.Chamada;
import br.com.caixasimples.ia.application.UsoDoModeloService.TetoDoDiaException;
import br.com.caixasimples.ia.application.UsoDoModeloService.UsoDeHoje;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.ForaDoSchemaException;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.RascunhoDoPedido;
import br.com.caixasimples.shared.FormatoDeTela;
import br.com.caixasimples.shared.UsuarioContext;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Lê o pedido colado e devolve o rascunho para o operador conferir antes de criar a comanda.
 *
 * <p><strong>Os dois perfis leem</strong> (RF30): quem atende o balcão é quem recebe o pedido. A
 * comanda é criada depois, pelo aplicativo, com as regras de sempre da venda, e fica de quem leu.
 *
 * <p><strong>Não cria venda nem guarda a entrada.</strong> O texto e o catálogo ficam na memória da
 * requisição, vão ao provedor sem o telefone e o e-mail e somem com ela; não passam a log, exceção nem
 * banco.
 *
 * <p><strong>A ordem das recusas é a do custo.</strong> O que se confere sem gastar nada vem antes da
 * reserva e não conta no teto: o usuário, a entrada, o recurso desligado, a Conta só leitura e o próprio
 * teto. Daí em diante a chamada chega ao provedor e conta, com rascunho ou com falha. A reserva, a
 * chamada e o registro de uso ficam na base de IA, sem transação em volta da chamada.
 */
@Service
public class LeituraDoPedidoService {

    /** Um pedido grande, com o cabeçalho de cada mensagem copiada, cabe com folga. */
    public static final int TAMANHO_MAXIMO_DO_TEXTO = 2_000;

    /**
     * O máximo de itens do catálogo por leitura. O aplicativo escolhe quais vão quando o catálogo tem
     * mais, para o custo de cada leitura não crescer com ele.
     */
    public static final int MAXIMO_DE_ITENS_DO_CATALOGO = 300;

    /** Os limites do nome e da unidade no cadastro do produto. */
    static final int TAMANHO_DO_NOME = 120;
    static final int TAMANHO_DA_UNIDADE = 60;

    private final UsoDoModeloService usos;
    private final ContaService contas;

    LeituraDoPedidoService(UsoDoModeloService usos, ContaService contas) {
        this.usos = usos;
        this.contas = contas;
    }

    /**
     * @param texto    o pedido como foi colado
     * @param catalogo o nome e a unidade dos itens que o pedido pode trazer, na ordem em que o
     *                 aparelho volta a eles
     * @throws br.com.caixasimples.shared.UsuarioNaoResolvidoException se não há usuário no contexto
     * @throws IllegalArgumentException se o texto ou o catálogo não servem
     */
    public RascunhoDoPedido lerTexto(String texto, List<ItemDoCatalogo> catalogo) {
        UsuarioContext.exigirAtual();
        String aparado = texto == null ? "" : texto.trim();
        if (aparado.isEmpty()) {
            throw new IllegalArgumentException("Cole o texto do pedido.");
        }
        if (aparado.length() > TAMANHO_MAXIMO_DO_TEXTO) {
            throw new IllegalArgumentException("O texto tem "
                    + FormatoDeTela.quantidade(BigDecimal.valueOf(aparado.length()))
                    + " caracteres; o limite é "
                    + FormatoDeTela.quantidade(BigDecimal.valueOf(TAMANHO_MAXIMO_DO_TEXTO))
                    + ". Cole só a parte do pedido.");
        }
        exigirCatalogo(catalogo);
        if (!usos.ligado()) {
            throw new LeituraDesligadaException();
        }
        try {
            // A mesma pergunta que o início da venda faz, que o operador também alcança: a leitura
            // começa uma comanda, e a Conta só leitura não começa nada no balcão.
            contas.exigirOperacao(Instant.now());
        } catch (ContaSomenteLeituraException somenteLeitura) {
            throw new IllegalStateException("A Conta está só leitura, sem o pagamento do plano, e a"
                    + " leitura do pedido volta com ele.");
        }

        String semContato = RemocaoDeContato.remover(aparado);
        PedidoAoModelo pedido = new PedidoAoModelo(InstrucaoDoPedido.INSTRUCAO,
                InstrucaoDoPedido.ESQUEMA_JSON, InstrucaoDoPedido.TOKENS_DE_SAIDA,
                InstrucaoDoPedido.mensagem(catalogo, semContato), null);
        Chamada chamada;
        try {
            chamada = usos.chamar(Funcionalidade.PEDIDO_POR_TEXTO, pedido);
        } catch (TetoDoDiaException teto) {
            throw new TetoDeLeiturasException(teto.teto(), teto.voltaEm());
        } catch (FalhaDoModelo falha) {
            throw new LeituraFalhouException(falha.motivo() == FalhaDoModelo.Motivo.TEMPO_ESGOTADO
                    ? Falha.TEMPO_ESGOTADO : Falha.PROVEDOR);
        }

        RascunhoDoPedido rascunho;
        try {
            rascunho = ValidacaoDoRascunhoDoPedido.validar(chamada.resposta().json(), catalogo,
                    semContato);
        } catch (ForaDoSchemaException fora) {
            usos.registrarForaDoSchema(chamada, fora.getMessage());
            throw new LeituraFalhouException(Falha.FORA_DO_SCHEMA);
        }
        usos.registrarRascunho(chamada, rascunho.itens().size());
        return rascunho;
    }

    /**
     * Se a leitura está ligada neste servidor e quantas ainda cabem hoje, para a tela decidir se mostra
     * o botão e dizer quanto falta.
     *
     * @throws br.com.caixasimples.shared.UsuarioNaoResolvidoException se não há usuário no contexto
     */
    public UsoDeHoje consultarUso() {
        UsuarioContext.exigirAtual();
        return usos.consultar(Recurso.PEDIDO);
    }

    /**
     * O aplicativo manda de 1 a 300 itens com nome, cortados pelo cadastro. Fora disso o pedido não veio
     * dele, ou veio de uma versão com defeito, e a recusa vem antes de qualquer gasto.
     */
    private static void exigirCatalogo(List<ItemDoCatalogo> catalogo) {
        if (catalogo == null || catalogo.isEmpty()) {
            throw new IllegalArgumentException("Cadastre os itens em Produtos antes de ler um pedido.");
        }
        if (catalogo.size() > MAXIMO_DE_ITENS_DO_CATALOGO) {
            throw new IllegalArgumentException("O catálogo enviado tem " + catalogo.size()
                    + " itens; o limite é " + MAXIMO_DE_ITENS_DO_CATALOGO + ".");
        }
        for (int posicao = 1; posicao <= catalogo.size(); posicao++) {
            ItemDoCatalogo item = catalogo.get(posicao - 1);
            String nome = item == null || item.nome() == null ? "" : item.nome().trim();
            if (nome.isEmpty()) {
                throw new IllegalArgumentException("O item " + posicao
                        + " do catálogo enviado está sem nome.");
            }
            if (nome.length() > TAMANHO_DO_NOME) {
                throw new IllegalArgumentException("O nome do item " + posicao
                        + " do catálogo enviado tem mais de " + TAMANHO_DO_NOME + " caracteres.");
            }
            if (item.unidade() != null && item.unidade().trim().length() > TAMANHO_DA_UNIDADE) {
                throw new IllegalArgumentException("A unidade do item " + posicao
                        + " do catálogo enviado tem mais de " + TAMANHO_DA_UNIDADE + " caracteres.");
            }
        }
    }

    /** Por que a chamada que chegou ao provedor não trouxe rascunho. */
    enum Falha { TEMPO_ESGOTADO, PROVEDOR, FORA_DO_SCHEMA }

    /** O servidor não tem provedor configurado. */
    public static class LeituraDesligadaException extends RuntimeException {

        LeituraDesligadaException() {
            super("A leitura do pedido não está disponível neste servidor. Lance os itens à mão no"
                    + " Vender.");
        }
    }

    /** A Conta já fez todas as leituras de pedido do dia. */
    public static class TetoDeLeiturasException extends RuntimeException {

        TetoDeLeiturasException(int teto, LocalDate voltaEm) {
            super("A Conta já fez as " + teto + " leituras de pedido de hoje. A leitura volta amanhã, "
                    + FormatoDeTela.data(voltaEm) + ".");
        }
    }

    /** A chamada chegou ao provedor e não trouxe rascunho; a leitura contou no teto. */
    public static class LeituraFalhouException extends RuntimeException {

        LeituraFalhouException(Falha falha) {
            super(switch (falha) {
                case TEMPO_ESGOTADO -> "A leitura passou de dois minutos e foi interrompida. Nada foi"
                        + " criado, e a leitura contou no limite do dia. Tente de novo, ou lance os itens"
                        + " à mão no Vender.";
                case FORA_DO_SCHEMA -> "A leitura voltou num formato que o sistema não entende. Nada"
                        + " foi criado, e a leitura contou no limite do dia. Tente de novo, ou lance os"
                        + " itens à mão no Vender.";
                case PROVEDOR -> "O serviço de leitura não respondeu. Nada foi criado, e a leitura"
                        + " contou no limite do dia. Tente de novo em alguns minutos, ou lance os itens à"
                        + " mão no Vender.";
            });
        }
    }
}
