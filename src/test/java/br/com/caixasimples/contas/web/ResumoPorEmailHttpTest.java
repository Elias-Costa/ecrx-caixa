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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.ObjectMapper;

/**
 * O resumo do caixa por e-mail, ligado ou desligado pelo próprio administrador, pela API: só ele
 * escolhe o dele, o operador não tem o que escolher, e a escolha vai ao log como evento de
 * segurança.
 */
@ExtendWith(OutputCaptureExtension.class)
class ResumoPorEmailHttpTest extends TesteDeIntegracao {

    private static final String SENHA = "uma senha longa de teste";

    @Autowired MockMvc http;
    @Autowired ObjectMapper json;
    @Autowired CriadorDeContaDeTeste criador;
    @Autowired AutenticadorDeTeste autenticador;

    @Test
    @DisplayName("o ADMIN começa recebendo, desliga e religa o próprio resumo, e cada escolha vai ao log sem o e-mail")
    void administradorEscolhe(CapturedOutput saida) throws Exception {
        String origem = "203.0.113.91";
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA);
        String admin = entrar(conta.email(), SENHA);
        meusDados(admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.recebeResumo").value(true));

        definir(admin, false, origem).andExpect(status().isNoContent());
        meusDados(admin).andExpect(jsonPath("$.recebeResumo").value(false));
        // Repetir não muda nada.
        definir(admin, false, origem).andExpect(status().isNoContent());
        meusDados(admin).andExpect(jsonPath("$.recebeResumo").value(false));

        definir(admin, true, origem).andExpect(status().isNoContent());
        meusDados(admin).andExpect(jsonPath("$.recebeResumo").value(true));

        String quem = "conta=" + conta.contaId() + " usuario=" + conta.usuarioId();
        assertThat(saida.getAll())
                .contains("evento=resumo_por_email.definido " + quem + " receber=false origem="
                        + origem)
                .contains("evento=resumo_por_email.definido " + quem + " receber=true origem="
                        + origem)
                .doesNotContain(conta.email());
    }

    @Test
    @DisplayName("o operador não escolhe o resumo, que nunca recebe, e os dados dele não trazem o campo")
    void operadorNaoEscolhe() throws Exception {
        ContaCriada conta = criador.criar("Padaria Central", SENHA);
        criador.contratar(conta.contaId());
        String admin = entrar(conta.email(), SENHA);
        String emailDoOperador = criarOperador(admin);
        // Com a senha provisória, o servidor só responde à troca; o operador escolhe a dele antes.
        String operador = autenticador.trocarSenhaProvisoria(emailDoOperador, SENHA,
                "outra frase longa escolhida pelo atendente");

        definir(operador, false, "203.0.113.92").andExpect(status().isForbidden());
        meusDados(operador).andExpect(status().isOk())
                .andExpect(jsonPath("$.perfil").value("OPERADOR"))
                .andExpect(jsonPath("$.recebeResumo").doesNotExist());
        // A recusa do operador não mexe no resumo do administrador.
        meusDados(admin).andExpect(jsonPath("$.recebeResumo").value(true));
    }

    @Test
    @DisplayName("sem a escolha no corpo, 400, e nada muda")
    void semEscolha() throws Exception {
        ContaCriada conta = criador.criar("Mercado da Praça", SENHA);
        String admin = entrar(conta.email(), SENHA);

        http.perform(put("/api/auth/resumo-por-email").with(comToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        meusDados(admin).andExpect(jsonPath("$.recebeResumo").value(true));
    }

    @Test
    @DisplayName("o ADMIN de outra Conta que desliga o dele não desliga o desta")
    void outraContaNaoAlcanca() throws Exception {
        ContaCriada contaA = criador.criar("Loja da Esquina", SENHA);
        ContaCriada contaB = criador.criar("Loja do Cais", SENHA);
        String adminA = entrar(contaA.email(), SENHA);
        String adminB = entrar(contaB.email(), SENHA);

        definir(adminB, false, "203.0.113.93").andExpect(status().isNoContent());

        meusDados(adminB).andExpect(jsonPath("$.recebeResumo").value(false));
        meusDados(adminA).andExpect(jsonPath("$.recebeResumo").value(true));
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

    private ResultActions definir(String token, boolean receber, String origem) throws Exception {
        return http.perform(put("/api/auth/resumo-por-email").with(comToken(token))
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
