package br.com.caixasimples.ia.application;

import br.com.caixasimples.ia.application.ModeloDeLinguagem.FalhaDoModelo;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.PedidoAoModelo;
import br.com.caixasimples.ia.application.ModeloDeLinguagem.RespostaDoModelo;
import br.com.caixasimples.ia.internal.UsoDoModelo;
import br.com.caixasimples.ia.internal.UsoDoModelo.Resultado;
import br.com.caixasimples.ia.internal.UsoDoModeloRepository;
import br.com.caixasimples.shared.FusoDeReferencia;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reserva o envio no teto do recurso, chama o modelo e registra como a chamada terminou. É o único
 * caminho até o provedor: um recurso que chamasse a porta direto não contaria no teto nem deixaria
 * registro.
 *
 * <p><strong>Não confere quem chama nem a Conta.</strong> O perfil, a entrada, o recurso desligado e a
 * Conta só leitura são recusas do recurso, com o texto de tela dele, e vêm antes de {@link #chamar}: o
 * que se recusa sem gastar nada não conta no teto.
 *
 * <p><strong>Sem transação em volta da chamada.</strong> A chamada ao provedor leva até dois minutos, e
 * uma transação aberta seguraria uma conexão do banco esse tempo todo. Cada passo que toca o banco abre
 * a sua: a reserva, antes, e o registro do resultado, depois. Daí em diante a chamada conta, com
 * rascunho ou com falha, porque custa nos dois casos e quem a faz falhar não renova o teto.
 */
@Service
public class UsoDoModeloService {

    private static final Logger log = LoggerFactory.getLogger(UsoDoModeloService.class);

    private final ModeloDeLinguagem modelo;
    private final UsoDoModeloRepository usos;

    UsoDoModeloService(ModeloDeLinguagem modelo, UsoDoModeloRepository usos) {
        this.modelo = modelo;
        this.usos = usos;
    }

    /** Se há provedor configurado neste servidor. */
    public boolean ligado() {
        return modelo.ligado();
    }

    /** Quantos envios do recurso ainda cabem hoje na Conta do contexto. */
    public UsoDeHoje consultar(Recurso recurso) {
        LocalDate hoje = hoje();
        long feitos = usos.countByRecursoAndDia(recurso, hoje);
        int teto = recurso.tetoPorDia();
        return new UsoDeHoje(modelo.ligado(), teto, (int) Math.max(0, teto - feitos),
                hoje.plusDays(1));
    }

    /**
     * Reserva o envio, chama o modelo e devolve o que ele escreveu, ainda sem conferir. Quem chama
     * confere e fecha o registro com {@link #registrarRascunho} ou {@link #registrarForaDoSchema}.
     *
     * @throws TetoDoDiaException     se a Conta já fez todos os envios do recurso hoje; nada é reservado
     * @throws IllegalStateException  se outro envio da Conta reservou a mesma ordem no mesmo instante
     * @throws FalhaDoModelo          se o provedor falhou; o envio fica registrado com a falha
     */
    public Chamada chamar(Funcionalidade funcionalidade, PedidoAoModelo pedido) {
        Objects.requireNonNull(funcionalidade, "funcionalidade nao pode ser nula");
        UsoDoModelo uso = reservar(funcionalidade);

        long inicio = System.nanoTime();
        RespostaDoModelo resposta;
        try {
            resposta = modelo.ler(pedido);
        } catch (FalhaDoModelo falha) {
            Resultado resultado = falha.motivo() == FalhaDoModelo.Motivo.TEMPO_ESGOTADO
                    ? Resultado.TEMPO_ESGOTADO : Resultado.FALHA_DO_PROVEDOR;
            uso.registrar(resultado, null, null, null, null, milissegundosDesde(inicio));
            usos.save(uso);
            // O diagnóstico do adaptador não leva o conteúdo enviado.
            log.warn("chamada ao modelo falhou: funcionalidade {}, modelo {}, resultado {},"
                    + " diagnostico {}", funcionalidade, modelo.nome(), resultado, falha.getMessage());
            throw falha;
        }
        return new Chamada(uso.getId(), funcionalidade, resposta, milissegundosDesde(inicio));
    }

    /** A resposta passou na conferência e virou rascunho com tantos itens. */
    @Transactional
    public void registrarRascunho(Chamada chamada, int itens) {
        registrar(chamada, Resultado.RASCUNHO, itens);
        log.info("leitura do modelo: funcionalidade {}, modelo {}, {} itens, tokens {} e {}, {} ms",
                chamada.funcionalidade(), modelo.nome(), itens, chamada.resposta().tokensDeEntrada(),
                chamada.resposta().tokensDeSaida(), chamada.latenciaMs());
    }

    /**
     * A resposta não passou na conferência.
     *
     * @param diagnostico o motivo, para o log, sem o conteúdo da resposta
     */
    @Transactional
    public void registrarForaDoSchema(Chamada chamada, String diagnostico) {
        registrar(chamada, Resultado.FORA_DO_SCHEMA, null);
        log.warn("leitura do modelo fora do schema: funcionalidade {}, modelo {}, diagnostico {}",
                chamada.funcionalidade(), modelo.nome(), diagnostico);
    }

    /**
     * Reserva o envio antes da chamada, numa transação própria, a do repositório. A contagem e a linha
     * nova não ficam na mesma transação, e não precisam: quem guarda o teto contra pedidos simultâneos é
     * o índice único da ordem no dia, que recusa a segunda linha com a mesma ordem no mesmo recurso.
     */
    private UsoDoModelo reservar(Funcionalidade funcionalidade) {
        Recurso recurso = funcionalidade.recurso();
        LocalDate hoje = hoje();
        long feitos = usos.countByRecursoAndDia(recurso, hoje);
        if (feitos >= recurso.tetoPorDia()) {
            throw new TetoDoDiaException(recurso.tetoPorDia(), hoje.plusDays(1));
        }
        UsoDoModelo uso = UsoDoModelo.reservar(funcionalidade, modelo.nome(), hoje, (int) feitos + 1,
                Instant.now());
        try {
            return usos.saveAndFlush(uso);
        } catch (DataIntegrityViolationException mesmaOrdem) {
            throw new IllegalStateException("Outro envio desta Conta começou ao mesmo tempo. Espere a"
                    + " leitura dele terminar e tente de novo.");
        }
    }

    private void registrar(Chamada chamada, Resultado resultado, Integer itens) {
        UsoDoModelo uso = usos.findById(chamada.usoId()).orElseThrow(() -> new IllegalStateException(
                "o envio reservado sumiu do registro de uso: " + chamada.usoId()));
        Integer entrada = chamada.resposta().tokensDeEntrada();
        Integer saida = chamada.resposta().tokensDeSaida();
        BigDecimal custo = entrada == null || saida == null ? null : modelo.custoEmDolar(entrada, saida);
        uso.registrar(resultado, itens, entrada, saida, custo, chamada.latenciaMs());
        usos.save(uso);
    }

    private static int milissegundosDesde(long inicio) {
        return (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - inicio) / 1_000_000);
    }

    private static LocalDate hoje() {
        return LocalDate.now(FusoDeReferencia.DO_BALCAO);
    }

    /**
     * Uma chamada que chegou ao provedor e voltou com texto, ainda sem conferência.
     *
     * @param usoId     a linha do registro de uso reservada para ela
     * @param latenciaMs quanto o provedor levou
     */
    public record Chamada(UUID usoId, Funcionalidade funcionalidade, RespostaDoModelo resposta,
            int latenciaMs) {
    }

    /**
     * O que a tela precisa saber antes de oferecer a leitura.
     *
     * @param ligado        se há provedor configurado neste servidor
     * @param teto          os envios do recurso por dia
     * @param restantesHoje quantos envios ainda cabem no dia do balcão
     * @param voltaEm       o dia em que o teto recomeça
     */
    public record UsoDeHoje(boolean ligado, int teto, int restantesHoje, LocalDate voltaEm) {
    }

    /**
     * A Conta já fez todos os envios do recurso hoje. Sem texto de tela: cada recurso diz a recusa com
     * as palavras dele.
     */
    public static class TetoDoDiaException extends RuntimeException {

        private final int teto;
        private final LocalDate voltaEm;

        TetoDoDiaException(int teto, LocalDate voltaEm) {
            super("teto do dia atingido: " + teto + " envios, volta em " + voltaEm);
            this.teto = teto;
            this.voltaEm = voltaEm;
        }

        public int teto() {
            return teto;
        }

        public LocalDate voltaEm() {
            return voltaEm;
        }
    }
}
