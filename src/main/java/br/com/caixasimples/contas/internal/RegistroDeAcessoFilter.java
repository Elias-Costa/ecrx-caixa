package br.com.caixasimples.contas.internal;

import br.com.caixasimples.shared.ContaId;
import br.com.caixasimples.shared.TenantContext;
import br.com.caixasimples.shared.UsuarioAutenticado;
import br.com.caixasimples.shared.UsuarioContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Escreve no {@link RegistroDeAcesso} cada requisição autenticada, com a Conta e o Usuário que
 * {@link IdentidadeDoTokenFilter} acabou de pôr nos contextos.
 *
 * <p>Só chega aqui a requisição que aquele filtro deixou seguir: o token recusado e a rota barrada pela
 * senha provisória param nele, e vão ao log como eventos de segurança, que não são uso da aplicação. O
 * pedido sem token não tem Conta nem Usuário, e também não gera linha. O login, que ainda não tem
 * token, é registrado pelo próprio caso de uso, o único que sabe de quem é a credencial.
 *
 * <p>Registra antes de a requisição ser atendida, porque o que a lei guarda é o instante do uso, e ele
 * vale mesmo que a resposta falhe.
 */
@Component
class RegistroDeAcessoFilter extends OncePerRequestFilter {

    private final RegistroDeAcesso registro;

    RegistroDeAcessoFilter(RegistroDeAcesso registro) {
        this.registro = registro;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest requisicao, HttpServletResponse resposta,
            FilterChain corrente) throws ServletException, IOException {

        Optional<ContaId> conta = TenantContext.atual();
        Optional<UsuarioAutenticado> usuario = UsuarioContext.atual();
        if (conta.isPresent() && usuario.isPresent()) {
            registro.registrar(conta.get(), usuario.get().usuarioId(), requisicao.getRemoteAddr(),
                    PortaDeOrigem.da(requisicao));
        }

        corrente.doFilter(requisicao, resposta);
    }
}
