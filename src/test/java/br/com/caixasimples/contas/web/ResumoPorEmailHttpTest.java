package br.com.caixasimples.contas.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.contas.AutenticadorDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/**
 * Os resumos por e-mail, o do caixa e o da semana, ligados ou desligados pelo próprio administrador,
 * pela API: só ele escolhe os dele, um à parte do outro, o operador não tem o que escolher, e cada
 * escolha vai ao log como evento de segurança.
 */
@ExtendWith(OutputCaptureExtension.class)
class ResumoPorEmailHttpTest extends TesteDeIntegracao {

    /** Cada resumo com a rota que o liga e desliga, o campo em que ele aparece e o evento do log. */
    enum Resumo {
        DO_CAIXA("/api/auth/resumo-por-email", "$.recebeResumo", "resumo_por_email.definido"),
        SEMANAL("/api/auth/resumo-semanal-por-email", "$.recebeResumoSemanal",
                "resumo_semanal_por_email.definido");

        final String rota;
        final String campo;
        final String evento;

        Resumo(String rota, String campo, String evento) {
            this.rota = rota;
            this.campo = campo;
            this.evento = evento;
        }
    }

    private static final String SENHA = "uma senha longa de teste";

    @Autowired MockMvc http;
    @Autowired ObjectMapper json;
    @Autowired CriadorDeContaDeTeste criador;
    @Autowired AutenticadorDeTeste autenticador;

    @ParameterizedTest
    @EnumSource
    @DisplayName("o ADMIN começa recebendo, desliga e religa o próprio resumo, e cada escolha vai ao log sem o e-mail")
    void administradorEscolhe(Resumo resumo, CapturedOutput saida) throws Exception {
        String origem = "203.0.113.91";
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        String admin = entrar(conta.email(), SENHA);
        meusDados(admin).andExpect(status().isOk())
                .andExpect(jsonPath(resumo.campo).value(true));

        definir(resumo, admin, false, origem).andExpect(status().isNoContent());
        meusDados(admin).andExpect(jsonPath(resumo.campo).value(false));
        // Repetir não muda nada.
        definir(resumo, admin, false, origem).andExpect(status().isNoContent());
        meusDados(admin).andExpect(jsonPath(resumo.campo).value(false));

        definir(resumo, admin, true, origem).andExpect(status().isNoContent());
        meusDados(admin).andExpect(jsonPath(resumo.campo).value(true));

        String quem = "conta=" + conta.contaId() + " usuario=" + conta.usuarioId();
        assertThat(saida.getAll())
                .contains("evento=" + resumo.evento + " " + quem + " receber=false origem=" + origem)
                .contains("evento=" + resumo.evento + " " + quem + " receber=true origem=" + origem)
                .doesNotContain(conta.email());
    }

    @Test
    @DisplayName("desligar um dos resumos não mexe no outro")
    void umNaoMexeNoOutro() throws Exception {
        ContaCriada conta = criador.criar("Empório do Bairro", SENHA);
        String admin = entrar(conta.email(), SENHA);

        definir(Resumo.DO_CAIXA, admin, false, "203.0.113.94").andExpect(status().isNoContent());
        meusDados(admin)
                .andExpect(jsonPath(Resumo.DO_CAIXA.campo).value(false))
                .andExpect(jsonPath(Resumo.SEMANAL.campo).value(true));

        definir(Resumo.DO_CAIXA, admin, true, "203.0.113.94").andExpect(status().isNoContent());
        definir(Resumo.SEMANAL, admin, false, "203.0.113.94").andExpect(status().isNoContent());
        meusDados(admin)
                .andExpect(jsonPath(Resumo.DO_CAIXA.campo).value(true))
                .andExpect(jsonPath(Resumo.SEMANAL.campo).value(false));
    }

    @Test
    @DisplayName("o operador não escolhe os resumos, que nunca recebe, e os dados dele não trazem os campos")
    void operadorNaoEscolhe() throws Exception {
        ContaCriada conta = criador.criar("Padaria Central", SENHA);
        criador.contratar(conta.contaId());
        String admin = entrar(conta.email(), SENHA);
        String emailDoOperador = criarOperador(admin);
        // Com a senha provisória, o servidor só responde à troca; o operador escolhe a dele antes.
        String operador = autenticador.trocarSenhaProvisoria(emailDoOperador, SENHA,
                "outra frase longa escolhida pelo atendente");

        for (Resumo resumo : Resumo.values()) {
            definir(resumo, operador, false, "203.0.113.92").andExpect(status().isForbidden());
            meusDados(operador).andExpect(status().isOk())
                    .andExpect(jsonPath("$.perfil").value("OPERADOR"))
                    .andExpect(jsonPath(resumo.campo).doesNotExist());
            // A recusa do operador não mexe no resumo do administrador.
            meusDados(admin).andExpect(jsonPath(resumo.campo).value(true));
        }
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("sem a escolha no corpo, 400, e nada muda")
    void semEscolha(Resumo resumo) throws Exception {
        ContaCriada conta = criador.criar("Mercado da Praça", SENHA);
        String admin = entrar(conta.email(), SENHA);

        http.perform(put(resumo.rota).with(comToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        meusDados(admin).andExpect(jsonPath(resumo.campo).value(true));
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("o ADMIN de outra Conta que desliga o dele não desliga o desta")
    void outraContaNaoAlcanca(Resumo resumo) throws Exception {
        ContaCriada contaA = criador.criar("Loja da Esquina", SENHA);
        ContaCriada contaB = criador.criar("Loja do Cais", SENHA);
        String adminA = entrar(contaA.email(), SENHA);
        String adminB = entrar(contaB.email(), SENHA);

        definir(resumo, adminB, false, "203.0.113.93").andExpect(status().isNoContent());

        meusDados(adminB).andExpect(jsonPath(resumo.campo).value(false));
        meusDados(adminA).andExpect(jsonPath(resumo.campo).value(true));
    }

    /** Um operador na Conta do administrador, criado pela API, com a senha de teste provisória. */
    private String criarOperador(String tokenDoAdmin) throws Exception {
        String email = "operador-" + UUID.randomUUID() + "@exemplo.test";
        http.perform(post("/api/usuarios").with(comToken(tokenDoAdmin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("nome", "Atendente", "perfil",
                                "OPERADOR", "email", email, "senha", SENHA))))
                .andExpect(status().isCreated());
        return email;
    }

    private ResultActions definir(Resumo resumo, String token, boolean receber, String origem)
            throws Exception {
        return http.perform(put(resumo.rota).with(comToken(token))
                .with(deOrigem(origem))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("receber", receber))));
    }

    private ResultActions meusDados(String token) throws Exception {
        return http.perform(get("/api/auth/meus-dados").with(comToken(token)));
    }

    private String entrar(String email, String senha) throws Exception {
        String corpo = http.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "senha", senha))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(corpo).get("token").asText();
    }

    private static RequestPostProcessor comToken(String token) {
        return requisicao -> {
            requisicao.addHeader("Authorization", "Bearer " + token);
            return requisicao;
        };
    }

    private static RequestPostProcessor deOrigem(String origem) {
        return requisicao -> {
            requisicao.setRemoteAddr(origem);
            return requisicao;
        };
    }
}
