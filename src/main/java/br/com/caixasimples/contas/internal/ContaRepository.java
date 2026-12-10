package br.com.caixasimples.contas.internal;

import java.util.List;
import java.util.UUID;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repositório da raiz de agregado {@code Conta}.
 *
 * <p>Atenção: {@code Conta} não tem {@code @TenantId}, porque o {@code id} dela <em>é</em> o
 * tenant, e portanto <strong>este repositório não é protegido por filtro automático</strong>.
 * Consulte-o sempre com o id vindo de {@code TenantContext.exigirAtual()}, nunca com um id recebido
 * na requisição; caso contrário, é acesso direto a objeto de outra conta.
 */
public interface ContaRepository extends JpaRepository<Conta, UUID> {

    /**
     * Serializa o primeiro acesso, as mudanças de configuração e as inativações de usuário da mesma
     * Conta. A trava não barra a conferência de chave estrangeira de quem insere linhas da Conta.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Conta c where c.id = :id")
    Optional<Conta> buscarParaAtualizar(UUID id);

    /**
     * Se o acesso da Conta está suspenso. Perguntado a cada requisição autenticada, com a Conta do
     * token, e no login, com a Conta da credencial que acabou de conferir a senha: nos dois casos o id
     * é o que a própria aplicação gravou, e não um valor do pedido. A Conta que não existe responde
     * falso, e a recusa dela fica com a leitura do Usuário.
     */
    @Query("select count(c) > 0 from Conta c where c.id = :id and c.suspensaEm is not null")
    boolean estaSuspensa(UUID id);

    /**
     * O id de cada Conta, da mais antiga para a mais nova.
     *
     * <p><strong>É a única consulta do sistema que devolve mais de uma Conta</strong>, e por isso não
     * traz nada além do id: quem a chama põe uma Conta de cada vez no contexto, e tudo o que lê depois
     * volta a ser filtrado por ela. Serve à tarefa agendada, que não tem requisição de onde tirar a
     * Conta; um fluxo de requisição que precise dela está errado.
     */
    @Query("select c.id from Conta c order by c.criadoEm, c.id")
    List<UUID> idsDeTodas();
}
