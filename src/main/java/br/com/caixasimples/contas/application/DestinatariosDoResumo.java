package br.com.caixasimples.contas.application;

import br.com.caixasimples.contas.internal.Conta;
import br.com.caixasimples.contas.internal.ContaRepository;
import br.com.caixasimples.contas.internal.CredencialRepository;
import br.com.caixasimples.contas.internal.Usuario;
import br.com.caixasimples.contas.internal.UsuarioRepository;
import br.com.caixasimples.shared.ContaId;
import br.com.caixasimples.shared.Perfil;
import br.com.caixasimples.shared.TenantContext;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Para quem vai cada resumo por e-mail, o do caixa fechado e o da semana, e com que nome de negócio: a
 * pergunta que relatórios, que os envia, faz a este módulo, dono da Conta, do plano e dos endereços de
 * e-mail.
 *
 * <p><strong>Não confere perfil, de propósito.</strong> Quem pergunta é um ouvinte de evento ou uma
 * tarefa agendada, que rodam sem usuário autenticado, na Conta que puseram no contexto. A resposta só
 * sai deste módulo para o envio, e nenhuma rota a devolve.
 *
 * <p><strong>Recebem os ADMIN ativos que não desligaram aquele resumo, e só eles.</strong> Os dois
 * trazem números que o operador não vê por perfil; enviar a ele contornaria por e-mail a regra que a
 * tela aplica. O ADMIN inativo, inclusive o bloqueado à espera da conclusão da inativação, também não
 * recebe. Cada ADMIN liga e desliga os seus em Minha conta, um à parte do outro, e a escolha é lida
 * aqui, no envio: quem desligou antes dele já não recebe.
 *
 * <p><strong>A Conta suspensa pelo mantenedor não recebe nada</strong>, porque ninguém dela entra
 * para ver o que o e-mail traria. A Conta só leitura recebe: o que os resumos contam é histórico, e os
 * relatórios continuam abertos a ela na tela.
 */
@Service
public class DestinatariosDoResumo {

    private final ContaRepository contas;
    private final UsuarioRepository usuarios;
    private final CredencialRepository credenciais;

    DestinatariosDoResumo(ContaRepository contas, UsuarioRepository usuarios,
            CredencialRepository credenciais) {
        this.contas = contas;
        this.usuarios = usuarios;
        this.credenciais = credenciais;
    }

    /**
     * Todas as Contas, da mais antiga para a mais nova, para o envio do resumo da semana passar por
     * elas, uma de cada vez. Só o id de cada uma: quem recebe, e com que números, é perguntado depois,
     * com aquela Conta no contexto.
     */
    @Transactional(readOnly = true)
    public List<ContaId> todasAsContas() {
        return contas.idsDeTodas().stream().map(ContaId::de).toList();
    }

    /**
     * Quem recebe o resumo de um caixa fechado na Conta do contexto, ou vazio quando ela não o recebe
     * hoje: suspensa, sem ADMIN ativo que o queira, ou já encerrada entre o fechamento e o envio.
     *
     * @throws br.com.caixasimples.shared.TenantNaoResolvidoException se não há conta no contexto
     */
    @Transactional(readOnly = true)
    public Optional<Destino> doResumoDoCaixa() {
        return destino(Usuario::isRecebeResumo);
    }

    /**
     * Quem recebe o resumo da semana na Conta do contexto, ou vazio, pelas mesmas razões do resumo do
     * caixa.
     *
     * @throws br.com.caixasimples.shared.TenantNaoResolvidoException se não há conta no contexto
     */
    @Transactional(readOnly = true)
    public Optional<Destino> doResumoSemanal() {
        return destino(Usuario::isRecebeResumoSemanal);
    }

    private Optional<Destino> destino(Predicate<Usuario> querReceber) {
        ContaId contaId = TenantContext.exigirAtual();
        // O id vem do contexto, posto por quem envia; nunca de um pedido.
        Optional<Conta> encontrada = contas.findById(contaId.valor());
        if (encontrada.isEmpty()) {
            return Optional.empty();
        }
        Conta conta = encontrada.get();
        if (conta.isSuspensa()) {
            return Optional.empty();
        }

        // A credencial não tem filtro de Conta; a busca parte de um Usuario já filtrado por ela.
        List<Destinatario> destinatarios = usuarios.findByAtivoTrue().stream()
                .filter(usuario -> usuario.getPerfil() == Perfil.ADMIN)
                .filter(querReceber)
                .sorted(Comparator.comparing(Usuario::getCriadoEm))
                .flatMap(usuario -> credenciais.findByUsuarioId(usuario.getId())
                        .map(credencial -> new Destinatario(usuario.getId(), credencial.getEmail()))
                        .stream())
                .toList();
        if (destinatarios.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Destino(conta.getNomeNegocio(), destinatarios));
    }

    /**
     * @param nomeNegocio   o nome que a Conta deu ao negócio, para o assunto do e-mail
     * @param destinatarios os ADMIN ativos que recebem o resumo, do mais antigo para o mais novo, nunca
     *                      vazio
     */
    public record Destino(String nomeNegocio, List<Destinatario> destinatarios) {

        public Destino {
            Objects.requireNonNull(nomeNegocio, "nomeNegocio nao pode ser nulo");
            destinatarios = List.copyOf(destinatarios);
        }
    }

    /**
     * @param usuarioId quem recebe, para o registro de que aquele resumo já foi a ele
     * @param email     o endereço de entrada dele, que só o envio lê
     */
    public record Destinatario(UUID usuarioId, String email) {

        public Destinatario {
            Objects.requireNonNull(usuarioId, "usuarioId nao pode ser nulo");
            Objects.requireNonNull(email, "email nao pode ser nulo");
        }
    }
}
