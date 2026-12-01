package br.com.caixasimples.importacao.web;

import br.com.caixasimples.importacao.application.LeituraDoCatalogoService.LeituraDesligadaException;
import br.com.caixasimples.importacao.application.LeituraDoCatalogoService.LeituraFalhouException;
import br.com.caixasimples.importacao.application.LeituraDoCatalogoService.TetoDeEnviosException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Os três erros que só a leitura do catálogo tem, cada um com o status que diz à tela o que fazer. A
 * mensagem é texto de tela, e a tela a mostra como veio. O contrato transversal de Problem Details fica
 * em shared, e a entrada inválida e a Conta só leitura saem por ele, como 400 e 409.
 *
 * <p>Precedência máxima porque o tratador transversal responde a qualquer exceção, e entre os advices o
 * primeiro que sabe tratar a exceção é o que responde.
 */
@RestControllerAdvice(basePackageClasses = ImportacaoController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ErrosDaImportacaoHttp {

    /** O servidor não tem provedor configurado: o recurso não existe aqui, por enquanto. */
    @ExceptionHandler(LeituraDesligadaException.class)
    ProblemDetail desligada(LeituraDesligadaException excecao) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, excecao.getMessage());
    }

    /** O teto do dia: a mensagem diz quando a leitura volta. */
    @ExceptionHandler(TetoDeEnviosException.class)
    ProblemDetail tetoAtingido(TetoDeEnviosException excecao) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, excecao.getMessage());
    }

    /**
     * O provedor falhou depois de receber o pedido. É 502, a falha de quem está atrás do servidor, e
     * vai em Problem Details: o aplicativo distingue esta resposta da do proxy sem a aplicação, que
     * marcaria o aparelho como sem servidor.
     */
    @ExceptionHandler(LeituraFalhouException.class)
    ProblemDetail falhou(LeituraFalhouException excecao) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, excecao.getMessage());
    }
}
