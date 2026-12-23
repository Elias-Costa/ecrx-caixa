package br.com.caixasimples.fiscal.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import br.com.caixasimples.TesteDeIntegracao;
import br.com.caixasimples.contas.CriadorDeContaDeTeste;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.ContaCriada;
import br.com.caixasimples.contas.CriadorDeContaDeTeste.UsuarioCriado;
import br.com.caixasimples.fiscal.internal.EmitenteFiscalService.DadosDoEmitente;
import br.com.caixasimples.fiscal.internal.EmitenteFiscalService.Endereco;
import br.com.caixasimples.shared.AcessoNegadoException;
import br.com.caixasimples.shared.TenantContext;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/** O cadastro do emitente contra o banco de verdade: gravar, corrigir, recusar e isolar por Conta. */
class EmitenteFiscalServiceTest extends TesteDeIntegracao {

    private static final String SENHA_DE_TESTE = "uma senha longa de teste";

    @Autowired
    private EmitenteFiscalService emitentes;

    @Autowired
    private EmitenteFiscalRepository repositorio;

    @Autowired
    private CriadorDeContaDeTeste criador;

    @AfterEach
    void limparContexto() {
        TenantContext.limpar();
    }

    @Test
    @DisplayName("a Conta sem emitente responde vazio, e o primeiro cadastro grava sem a pontuação")
    void cadastra() {
        ContaCriada conta = criador.criar("Cafeteria Aurora", SENHA_DE_TESTE);
        conta.comoUsuario(() -> assertThat(emitentes.consultar()).isEmpty());

        DadosDoEmitente gravado = conta.comoUsuario(() -> emitentes.salvar(new DadosDoEmitente(
                " 11.222.333/0001-81 ", "123.456.789", " Aurora Alimentos Ltda ", "Cafeteria Aurora",
                RegimeTributario.SIMPLES_NACIONAL, "5611-2/03",
                new Endereco("Rua das Flores", "100", "Sala 2", "Centro", "2927408", "Salvador",
                        Uf.BA, "40.000-000"),
                " contato@aurora.example ")));

        assertThat(gravado).isEqualTo(new DadosDoEmitente("11222333000181", "123456789",
                "Aurora Alimentos Ltda", "Cafeteria Aurora", RegimeTributario.SIMPLES_NACIONAL,
                "5611203",
                new Endereco("Rua das Flores", "100", "Sala 2", "Centro", "2927408", "Salvador",
                        Uf.BA, "40000000"),
                "contato@aurora.example"));
        conta.comoUsuario(() -> assertThat(emitentes.consultar()).contains(gravado));
    }

    @Test
    @DisplayName("corrigir troca os campos na mesma linha, e o opcional em branco vira ausente")
    void corrige() {
        ContaCriada conta = criador.criar("Loja da Esquina", SENHA_DE_TESTE);
        conta.comoUsuario(() -> emitentes.salvar(valido()));
        EmitenteFiscalEntity antes = linhaDe(conta);

        DadosDoEmitente corrigido = new DadosDoEmitente("12.abc.345/01de-35", "  ",
                "Loja da Esquina Comercio Ltda", "", RegimeTributario.MEI, "4712100",
                new Endereco("Avenida Brasil", "S/N", " ", "Industrial", "3550308", "São Paulo",
                        Uf.SP, "01000-000"),
                "loja@esquina.example");
        conta.comoUsuario(() -> emitentes.salvar(corrigido));

        EmitenteFiscalEntity depois = linhaDe(conta);
        assertThat(depois.getId()).isEqualTo(antes.getId());
        assertThat(depois.getCriadoEm()).isEqualTo(antes.getCriadoEm());
        assertThat(depois.getAtualizadoEm()).isAfter(antes.getAtualizadoEm());
        assertThat(depois.paraDados()).isEqualTo(new DadosDoEmitente("12ABC34501DE35", null,
                "Loja da Esquina Comercio Ltda", null, RegimeTributario.MEI, "4712100",
                new Endereco("Avenida Brasil", "S/N", null, "Industrial", "3550308", "São Paulo",
                        Uf.SP, "01000000"),
                "loja@esquina.example"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("recusas")
    @DisplayName("o campo que falta ou não confere é recusado pelo nome, e nada é gravado")
    void recusa(String motivo, UnaryOperator<DadosDoEmitente> estrago) {
        ContaCriada conta = criador.criar("Oficina do Bairro", SENHA_DE_TESTE);

        conta.comoUsuario(() -> assertThatIllegalArgumentException()
                .isThrownBy(() -> emitentes.salvar(estrago.apply(valido())))
                .withMessageContaining(motivo));

        conta.comoUsuario(() -> assertThat(emitentes.consultar()).isEmpty());
    }

    static Stream<Arguments> recusas() {
        String longo = "x".repeat(61);
        return Stream.of(
                caso("Informe o CNPJ.", d -> comCnpj(d, " ")),
                caso("14 caracteres", d -> comCnpj(d, "1122233300018")),
                caso("dígitos verificadores", d -> comCnpj(d, "11.222.333/0001-82")),
                caso("2 a 14 dígitos", d -> comInscricao(d, "ISENTO")),
                caso("Informe a razão social.", d -> comRazaoSocial(d, null)),
                caso("razão social com 61 caracteres", d -> comRazaoSocial(d, longo)),
                caso("nome fantasia com 61 caracteres", d -> comNomeFantasia(d, longo)),
                caso("Informe o regime tributário.", d -> comRegime(d, null)),
                caso("CNAE da atividade principal tem 7 dígitos", d -> comCnae(d, "561120")),
                caso("Informe o endereço.", d -> comEndereco(d, null)),
                caso("Informe o logradouro.", d -> comEndereco(d, new Endereco("", "1", null,
                        "Centro", "2927408", "Salvador", Uf.BA, "40000000"))),
                caso("Informe o número do endereço, ou S/N.", d -> comEndereco(d, new Endereco(
                        "Rua A", null, null, "Centro", "2927408", "Salvador", Uf.BA, "40000000"))),
                caso("complemento do endereço com 61", d -> comEndereco(d, new Endereco("Rua A", "1",
                        longo, "Centro", "2927408", "Salvador", Uf.BA, "40000000"))),
                caso("Informe o bairro.", d -> comEndereco(d, new Endereco("Rua A", "1", null, null,
                        "2927408", "Salvador", Uf.BA, "40000000"))),
                caso("Informe o município.", d -> comEndereco(d, new Endereco("Rua A", "1", null,
                        "Centro", "2927408", null, Uf.BA, "40000000"))),
                caso("Informe o estado.", d -> comEndereco(d, new Endereco("Rua A", "1", null,
                        "Centro", "2927408", "Salvador", null, "40000000"))),
                caso("IBGE tem 7 dígitos", d -> comEndereco(d, new Endereco("Rua A", "1", null,
                        "Centro", "292740", "Salvador", Uf.BA, "40000000"))),
                caso("não é do estado SP", d -> comEndereco(d, new Endereco("Rua A", "1", null,
                        "Centro", "2927408", "Salvador", Uf.SP, "40000000"))),
                caso("O CEP tem 8 dígitos", d -> comEndereco(d, new Endereco("Rua A", "1", null,
                        "Centro", "2927408", "Salvador", Uf.BA, "4000000"))),
                caso("Informe o e-mail.", d -> comEmail(d, null)),
                caso("a arroba e o domínio", d -> comEmail(d, "contato.aurora.example")),
                caso("e-mail com 181 caracteres",
                        d -> comEmail(d, "x".repeat(171) + "@a.example")));
    }

    @Test
    @DisplayName("a correção recusada não altera nenhum campo do emitente gravado")
    void correcaoRecusadaNaoGravaMetade() {
        ContaCriada conta = criador.criar("Padaria Nova", SENHA_DE_TESTE);
        DadosDoEmitente antes = conta.comoUsuario(() -> emitentes.salvar(valido()));

        DadosDoEmitente comErroNoFim = comEmail(comRazaoSocial(valido(), "Outra Razao"), "invalido");
        conta.comoUsuario(() -> assertThatIllegalArgumentException()
                .isThrownBy(() -> emitentes.salvar(comErroNoFim)));

        conta.comoUsuario(() -> assertThat(emitentes.consultar()).contains(antes));
    }

    @Test
    @DisplayName("o operador não lê nem grava o emitente (RF30)")
    void operadorNaoAlcanca() {
        ContaCriada conta = criador.criar("Salao da Praca", SENHA_DE_TESTE);
        UsuarioCriado operador = criador.criarOperadorEm(conta.contaId(), "Atendente");

        operador.comoUsuario(() -> {
            assertThatExceptionOfType(AcessoNegadoException.class)
                    .isThrownBy(() -> emitentes.consultar());
            assertThatExceptionOfType(AcessoNegadoException.class)
                    .isThrownBy(() -> emitentes.salvar(valido()));
        });
    }

    @Test
    @DisplayName("a Conta só leitura continua corrigindo o cadastro do emitente")
    void somenteLeituraCorrige() {
        ContaCriada conta = criador.criar("Banca do Porto", SENHA_DE_TESTE);
        criador.deixarSomenteLeitura(conta.contaId());

        conta.comoUsuario(() -> emitentes.salvar(valido()));

        conta.comoUsuario(() -> assertThat(emitentes.consultar()).isPresent());
    }

    @Test
    @DisplayName("a Conta B não lê nem altera o emitente da Conta A, pelo caso de uso ou pelo repositório (RNF05)")
    void isolaPorConta() {
        ContaCriada contaA = criador.criar("Negocio A", SENHA_DE_TESTE);
        ContaCriada contaB = criador.criar("Negocio B", SENHA_DE_TESTE);
        DadosDoEmitente deA = contaA.comoUsuario(() -> emitentes.salvar(valido()));
        UUID idDeA = linhaDe(contaA).getId();

        contaB.comoUsuario(() -> {
            assertThat(emitentes.consultar()).isEmpty();
            assertThat(repositorio.findById(idDeA)).isEmpty();
            assertThat(repositorio.findAll()).isEmpty();
            emitentes.salvar(comRazaoSocial(valido(), "Negocio B Ltda"));
        });

        contaA.comoUsuario(() -> assertThat(emitentes.consultar()).contains(deA));
        assertThat(linhaDe(contaA).getContaId()).isEqualTo(contaA.contaId());
        assertThat(linhaDe(contaB).getContaId()).isEqualTo(contaB.contaId());
    }

    @Test
    @DisplayName("o banco recusa o segundo emitente da mesma Conta")
    void umPorConta() {
        ContaCriada conta = criador.criar("Mercado Central", SENHA_DE_TESTE);
        conta.comoUsuario(() -> emitentes.salvar(valido()));

        EmitenteFiscalEntity existente = linhaDe(conta);
        EmitenteFiscalEntity segundo =
                new EmitenteFiscalEntity(UUID.randomUUID(), existente.getCriadoEm());
        segundo.definir(valido(), existente.getAtualizadoEm());

        TenantContext.executarComo(conta.contaId(), () ->
                assertThatExceptionOfType(DataIntegrityViolationException.class)
                        .isThrownBy(() -> repositorio.saveAndFlush(segundo))
                        .withMessageContaining("uq_emitente_fiscal_conta"));
    }

    private EmitenteFiscalEntity linhaDe(ContaCriada conta) {
        return TenantContext.executarComo(conta.contaId(), () ->
                repositorio.buscarDaConta().orElseThrow());
    }

    private static Arguments caso(String motivo, UnaryOperator<DadosDoEmitente> estrago) {
        return Arguments.of(motivo, estrago);
    }

    private static DadosDoEmitente valido() {
        return new DadosDoEmitente("11222333000181", null, "Aurora Alimentos Ltda", null,
                RegimeTributario.SIMPLES_NACIONAL, "5611203",
                new Endereco("Rua das Flores", "100", null, "Centro", "2927408", "Salvador", Uf.BA,
                        "40000000"),
                "contato@aurora.example");
    }

    private static DadosDoEmitente comCnpj(DadosDoEmitente d, String cnpj) {
        return new DadosDoEmitente(cnpj, d.inscricaoEstadual(), d.razaoSocial(), d.nomeFantasia(),
                d.regime(), d.cnae(), d.endereco(), d.email());
    }

    private static DadosDoEmitente comInscricao(DadosDoEmitente d, String inscricao) {
        return new DadosDoEmitente(d.cnpj(), inscricao, d.razaoSocial(), d.nomeFantasia(),
                d.regime(), d.cnae(), d.endereco(), d.email());
    }

    private static DadosDoEmitente comRazaoSocial(DadosDoEmitente d, String razaoSocial) {
        return new DadosDoEmitente(d.cnpj(), d.inscricaoEstadual(), razaoSocial, d.nomeFantasia(),
                d.regime(), d.cnae(), d.endereco(), d.email());
    }

    private static DadosDoEmitente comNomeFantasia(DadosDoEmitente d, String nomeFantasia) {
        return new DadosDoEmitente(d.cnpj(), d.inscricaoEstadual(), d.razaoSocial(), nomeFantasia,
                d.regime(), d.cnae(), d.endereco(), d.email());
    }

    private static DadosDoEmitente comRegime(DadosDoEmitente d, RegimeTributario regime) {
        return new DadosDoEmitente(d.cnpj(), d.inscricaoEstadual(), d.razaoSocial(),
                d.nomeFantasia(), regime, d.cnae(), d.endereco(), d.email());
    }

    private static DadosDoEmitente comCnae(DadosDoEmitente d, String cnae) {
        return new DadosDoEmitente(d.cnpj(), d.inscricaoEstadual(), d.razaoSocial(),
                d.nomeFantasia(), d.regime(), cnae, d.endereco(), d.email());
    }

    private static DadosDoEmitente comEndereco(DadosDoEmitente d, Endereco endereco) {
        return new DadosDoEmitente(d.cnpj(), d.inscricaoEstadual(), d.razaoSocial(),
                d.nomeFantasia(), d.regime(), d.cnae(), endereco, d.email());
    }

    private static DadosDoEmitente comEmail(DadosDoEmitente d, String email) {
        return new DadosDoEmitente(d.cnpj(), d.inscricaoEstadual(), d.razaoSocial(),
                d.nomeFantasia(), d.regime(), d.cnae(), d.endereco(), email);
    }
}
