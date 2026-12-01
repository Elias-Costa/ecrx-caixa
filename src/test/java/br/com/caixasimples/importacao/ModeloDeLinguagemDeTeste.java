package br.com.caixasimples.importacao;

import br.com.caixasimples.importacao.application.ModeloDeLinguagem;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * O provedor do modelo nos testes: a suíte não toca a rede nem um modelo de verdade. Responde o JSON
 * combinado, falha do jeito pedido ou fica desligado, e guarda os pedidos que recebeu. O mesmo objeto
 * serve a todos os testes, então quem muda o comportamento o devolve com {@link #restaurar()}.
 */
public class ModeloDeLinguagemDeTeste implements ModeloDeLinguagem {

    /** Dois itens claros, para quem só precisa de uma leitura que funcione. */
    public static final String DOIS_ITENS = """
            {"itens": [
              {"nome": "Café coado", "preco": 5.5, "unidade": "un", "categoria": "Bebidas", "tipo": "PRODUTO"},
              {"nome": "Pão de queijo", "preco": 4.00, "unidade": null, "categoria": "Salgados", "tipo": "PRODUTO"}
            ]}
            """;

    private final List<PedidoAoModelo> pedidos = new CopyOnWriteArrayList<>();

    private volatile boolean ligado = true;
    private volatile String resposta = DOIS_ITENS;
    private volatile FalhaDoModelo.Motivo falha;

    @Override
    public boolean ligado() {
        return ligado;
    }

    @Override
    public String nome() {
        return "teste:modelo-falso";
    }

    /** Um centavo por mil tokens de entrada e dois por mil de saída, para o custo ter conta visível. */
    @Override
    public BigDecimal custoEmDolar(int tokensDeEntrada, int tokensDeSaida) {
        return new BigDecimal("0.00001").multiply(BigDecimal.valueOf(tokensDeEntrada))
                .add(new BigDecimal("0.00002").multiply(BigDecimal.valueOf(tokensDeSaida)));
    }

    @Override
    public RespostaDoModelo ler(PedidoAoModelo pedido) {
        pedidos.add(pedido);
        if (falha != null) {
            throw new FalhaDoModelo(falha, "falha combinada no teste", null);
        }
        return new RespostaDoModelo(resposta, 1200, 300);
    }

    public void responder(String json) {
        this.resposta = json;
        this.falha = null;
    }

    public void falhar(FalhaDoModelo.Motivo motivo) {
        this.falha = motivo;
    }

    public void desligar() {
        this.ligado = false;
    }

    public List<PedidoAoModelo> pedidos() {
        return List.copyOf(pedidos);
    }

    public void restaurar() {
        ligado = true;
        resposta = DOIS_ITENS;
        falha = null;
        pedidos.clear();
    }
}
