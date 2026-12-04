package br.com.caixasimples.pedidos.web;

import br.com.caixasimples.ia.application.UsoDoModeloService.UsoDeHoje;
import br.com.caixasimples.pedidos.application.ItemDoCatalogo;
import br.com.caixasimples.pedidos.application.LeituraDoPedidoService;
import br.com.caixasimples.pedidos.application.ValidacaoDoRascunhoDoPedido.RascunhoDoPedido;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Entrada HTTP da leitura do pedido colado. O texto e o catálogo chegam juntos em JSON; a rota devolve
 * o rascunho e não cria venda: quem cria a comanda é o aplicativo, depois da conferência.
 */
@RestController
@RequestMapping("/api/pedidos")
class PedidosController {

    private final LeituraDoPedidoService leitura;

    PedidosController(LeituraDoPedidoService leitura) {
        this.leitura = leitura;
    }

    @PostMapping("/texto")
    RascunhoDoPedido lerTexto(@RequestBody PedidoDeTexto pedido) {
        return leitura.lerTexto(pedido.texto(), pedido.catalogo());
    }

    @GetMapping("/uso")
    UsoDeHoje uso() {
        return leitura.consultarUso();
    }

    record PedidoDeTexto(String texto, List<ItemDoCatalogo> catalogo) {
    }
}
