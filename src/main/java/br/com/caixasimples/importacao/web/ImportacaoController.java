package br.com.caixasimples.importacao.web;

import br.com.caixasimples.importacao.application.LeituraDoCatalogoService;
import br.com.caixasimples.importacao.application.LeituraDoCatalogoService.UsoDeHoje;
import br.com.caixasimples.importacao.application.ValidacaoDoRascunho.Rascunho;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Entrada HTTP da leitura do catálogo. A foto chega em multipart, a única rota assim no sistema,
 * porque em base64 dentro do JSON ela pesaria um terço a mais contra o mesmo limite do corpo; o texto
 * chega em JSON, como nas outras rotas.
 *
 * <p>A foto fica na memória: o limiar do multipart é o próprio limite do corpo, e nada vai a arquivo
 * temporário. Nenhuma das duas rotas grava produto; elas devolvem o rascunho, e quem grava é o
 * aplicativo, depois da revisão.
 */
@RestController
@RequestMapping("/api/importacao")
class ImportacaoController {

    private final LeituraDoCatalogoService leitura;

    ImportacaoController(LeituraDoCatalogoService leitura) {
        this.leitura = leitura;
    }

    @PostMapping(path = "/foto", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Rascunho lerFoto(@RequestPart("foto") MultipartFile foto) throws IOException {
        return leitura.lerFoto(foto.getBytes());
    }

    @PostMapping("/texto")
    Rascunho lerTexto(@RequestBody PedidoDeTexto pedido) {
        return leitura.lerTexto(pedido.texto());
    }

    @GetMapping("/uso")
    UsoDeHoje uso() {
        return leitura.consultarUso();
    }

    record PedidoDeTexto(String texto) {
    }
}
