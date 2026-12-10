package br.com.caixasimples.relatorios.internal;

import br.com.caixasimples.contas.application.DestinatariosDoResumo;
import br.com.caixasimples.contas.application.DestinatariosDoResumo.Destinatario;
import br.com.caixasimples.contas.application.DestinatariosDoResumo.Destino;
import br.com.caixasimples.shared.ContaId;
import br.com.caixasimples.shared.PilhaSemMensagens;
import br.com.caixasimples.shared.TenantContext;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Manda por e-mail, na segunda-feira, o resumo da semana que terminou, a cada administrador que não o
 * desligou.
 *
 * <p><strong>Uma volta por hora, das 7h às 23h, e cada uma manda só a quem falta.</strong> Cada envio
 * aceito pelo provedor vira uma linha em {@link EnvioDoResumoSemanal}, e a volta seguinte pula quem já a
 * tem. É o que recupera um reinício no meio da lista, um servidor fora do ar às 7h e um provedor que
 * falhou, sem mandar o mesmo e-mail duas vezes. A linha vem depois do envio: uma queda entre os dois
 * repete o e-mail, o que é raro e incomoda menos do que nunca recebê-lo.
 *
 * <p><strong>Uma Conta por vez, e não um evento por Conta</strong> como no resumo do caixa, que sai
 * espalhado pelo dia. Aqui todas as Contas venceriam no mesmo instante, com o balcão abrindo, e
 * disputariam entre si a máquina, as conexões do banco e o limite de envios por segundo do provedor.
 *
 * <p><strong>A Conta entra no contexto antes de qualquer transação.</strong> O Hibernate prende a sessão
 * à Conta que vale na abertura; com a ordem trocada, toda consulta voltaria vazia. É o mesmo cuidado de
 * {@link ResumoDoFechamentoListener}, e pelo mesmo motivo a transação só lê e o envio fica fora dela: uma
 * chamada lenta ao provedor não segura uma conexão do banco. A leitura é repetível porque são várias
 * consultas, e uma venda cancelada entre duas delas faria os números não fecharem.
 *
 * <p>A falha no envio a um administrador, ou numa Conta inteira, deixa uma linha de aviso e não para as
 * outras. Na última volta ela vira linha de erro, que alerta o mantenedor: depois das 23h ninguém tenta
 * de novo, e aquela semana fica sem resumo.
 *
 * <p>Sem remetente configurado, o resumo está desligado, como o do caixa. Só existe com servidor web,
 * pelo motivo dado em {@link ReenvioDoResumo}.
 */
@Component
@ConditionalOnWebApplication
class VoltaDoResumoSemanal {

    private static final Logger log = LoggerFactory.getLogger(VoltaDoResumoSemanal.class);

    private final DestinatariosDoResumo destinatarios;
    private final EnvioDoResumoSemanalRepository envios;
    private final MontagemDoResumoDaSemana montagem;
    private final EnvioDoResumoSes provedor;
    private final TransactionTemplate leitura;
    private final String remetente;

    VoltaDoResumoSemanal(DestinatariosDoResumo destinatarios, EnvioDoResumoSemanalRepository envios,
            MontagemDoResumoDaSemana montagem, EnvioDoResumoSes provedor,
            PlatformTransactionManager transacoes,
            @Value("${ecrx-caixa.resumo.remetente:}") String remetente) {
        this.destinatarios = destinatarios;
        this.envios = envios;
        this.montagem = montagem;
        this.provedor = provedor;
        this.leitura = new TransactionTemplate(transacoes);
        this.leitura.setReadOnly(true);
        this.leitura.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.remetente = remetente;
    }

    /**
     * Em toda hora cheia, de todo dia: quem decide se é hora de mandar é {@link SemanaResumida}, no fuso
     * do balcão, e não a expressão daqui, que é lida no fuso da máquina.
     */
    @Scheduled(cron = "0 0 * * * *")
    void aCadaHora() {
        percorrerAsContas(Instant.now());
    }

    void percorrerAsContas(Instant agora) {
        Optional<SemanaResumida> aEnviar = SemanaResumida.aEnviarEm(agora);
        if (aEnviar.isEmpty() || remetente.isBlank()) {
            return;
        }
        SemanaResumida semana = aEnviar.get();
        boolean ultimaVolta = SemanaResumida.ultimaVolta(agora);

        List<ContaId> contas = destinatarios.todasAsContas();
        Contagem total = Contagem.NADA;
        for (ContaId conta : contas) {
            total = total.mais(mandarNaConta(conta, semana, ultimaVolta));
        }
        log.info("resumo_semanal.volta semana={} contas={} enviados={} falhas={}", semana.segunda(),
                contas.size(), total.enviados(), total.falhas());
    }

    private Contagem mandarNaConta(ContaId conta, SemanaResumida semana, boolean ultimaVolta) {
        try {
            // A Conta primeiro, as transações depois. Ver o javadoc da classe.
            return TenantContext.executarComo(conta, () -> mandarAQuemFalta(conta, semana, ultimaVolta));
        } catch (RuntimeException falha) {
            // A falha numa Conta não deixa as outras sem resumo.
            registrarFalha(conta, semana, falha, ultimaVolta);
            return Contagem.FALHA;
        }
    }

    private Contagem mandarAQuemFalta(ContaId conta, SemanaResumida semana, boolean ultimaVolta) {
        Optional<Destino> destino = destinatarios.doResumoSemanal();
        if (destino.isEmpty()) {
            return Contagem.NADA;
        }
        Set<UUID> jaReceberam = envios.findBySemana(semana.segunda()).stream()
                .map(EnvioDoResumoSemanal::getUsuarioId)
                .collect(Collectors.toSet());
        List<Destinatario> faltam = destino.get().destinatarios().stream()
                .filter(destinatario -> !jaReceberam.contains(destinatario.usuarioId()))
                .toList();
        if (faltam.isEmpty()) {
            return Contagem.NADA;
        }
        Optional<ResumoDaSemana> resumo = leitura.execute(status -> montagem.da(semana));
        if (resumo == null || resumo.isEmpty()) {
            // Semana sem venda não gera e-mail.
            return Contagem.NADA;
        }

        String assunto = TextoDoResumoDaSemana.assunto(destino.get().nomeNegocio(), semana);
        String corpo = TextoDoResumoDaSemana.corpo(destino.get().nomeNegocio(), resumo.get());
        Contagem daConta = Contagem.NADA;
        for (Destinatario destinatario : faltam) {
            try {
                provedor.enviar(remetente, destinatario.email(), assunto, corpo);
                envios.save(new EnvioDoResumoSemanal(destinatario.usuarioId(), semana, Instant.now()));
                daConta = daConta.mais(Contagem.ENVIO);
            } catch (RuntimeException falha) {
                // A falha de um administrador não deixa o outro sem resumo.
                registrarFalha(conta, semana, falha, ultimaVolta);
                daConta = daConta.mais(Contagem.FALHA);
            }
        }
        if (daConta.enviados() > 0) {
            log.info("resumo_semanal.enviado conta={} semana={} destinatarios={}", conta,
                    semana.segunda(), daConta.enviados());
        }
        return daConta;
    }

    /** Só o tipo e as linhas: a mensagem do provedor pode trazer o endereço do destinatário. */
    private static void registrarFalha(ContaId conta, SemanaResumida semana, RuntimeException falha,
            boolean ultimaVolta) {
        if (ultimaVolta) {
            log.error("resumo_semanal.abandonado conta={} semana={} erro={}", conta, semana.segunda(),
                    PilhaSemMensagens.de(falha));
        } else {
            log.warn("resumo_semanal.falhou conta={} semana={} erro={}", conta, semana.segunda(),
                    falha.getClass().getName());
        }
    }

    /** Quantos envios saíram e quantos falharam, para a linha que resume a volta. */
    private record Contagem(int enviados, int falhas) {

        private static final Contagem NADA = new Contagem(0, 0);
        private static final Contagem ENVIO = new Contagem(1, 0);
        private static final Contagem FALHA = new Contagem(0, 1);

        private Contagem mais(Contagem outra) {
            return new Contagem(enviados + outra.enviados, falhas + outra.falhas);
        }
    }
}
