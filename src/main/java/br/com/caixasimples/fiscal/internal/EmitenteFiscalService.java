package br.com.caixasimples.fiscal.internal;

import br.com.caixasimples.shared.ContaId;
import br.com.caixasimples.shared.DigitosVerificadores;
import br.com.caixasimples.shared.LimiteDeTexto;
import br.com.caixasimples.shared.UsuarioContext;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.hibernate.annotations.TenantId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * O cadastro do emitente: o negócio como o documento fiscal o descreve, um por Conta.
 *
 * <p><strong>Este arquivo é o slice inteiro</strong>, caso de uso, entidade e repositório, como o do
 * cliente: hoje são campos conferidos um a um, sem estado que mude nem regra entre eles que peça um
 * agregado. O agregado nasce com o certificado e o ambiente de emissão, que trazem a regra de quando um
 * emitente pode emitir de verdade.
 *
 * <p>Sem rota de propósito: nenhum negócio informa o CNPJ e o endereço antes de haver nota para emitir.
 *
 * <p>Os dois casos de uso são só do administrador (RF30). Valem também com a Conta só leitura: o cadastro
 * não põe nem tira dinheiro do balcão.
 */
@Service
public class EmitenteFiscalService {

    private final EmitenteFiscalRepository emitentes;

    EmitenteFiscalService(EmitenteFiscalRepository emitentes) {
        this.emitentes = emitentes;
    }

    /**
     * Grava o emitente da Conta: cria na primeira vez e troca todos os campos nas seguintes. Um caso de
     * uso só, porque a Conta tem um emitente e quem corrige um campo manda o cadastro inteiro.
     *
     * <p>De dois primeiros cadastros simultâneos, o índice único da Conta recusa o segundo.
     *
     * @return os dados como ficaram gravados, sem pontuação nem espaço nas pontas
     * @throws IllegalArgumentException se falta um campo obrigatório ou um valor não confere
     */
    @Transactional
    public DadosDoEmitente salvar(DadosDoEmitente dados) {
        UsuarioContext.exigirAdmin();
        Objects.requireNonNull(dados, "dados do emitente nao podem ser nulos");

        // O banco guarda microssegundos; truncado aqui, o instante devolvido é o gravado.
        Instant agora = Instant.now().truncatedTo(ChronoUnit.MICROS);
        EmitenteFiscalEntity linha = emitentes.buscarDaConta()
                .orElseGet(() -> new EmitenteFiscalEntity(UUID.randomUUID(), agora));
        linha.definir(dados, agora);
        return emitentes.save(linha).paraDados();
    }

    /** O emitente da Conta, vazio enquanto ninguém o cadastrou. */
    @Transactional(readOnly = true)
    public Optional<DadosDoEmitente> consultar() {
        UsuarioContext.exigirAdmin();
        return emitentes.buscarDaConta().map(EmitenteFiscalEntity::paraDados);
    }

    /**
     * @param cnpj              com ou sem pontuação; aceita o alfanumérico
     * @param inscricaoEstadual opcional: quem só presta serviço pode não ter
     * @param nomeFantasia      opcional
     * @param cnae              a atividade principal, com sete dígitos, com ou sem pontuação
     * @param email             o contato do negócio para os assuntos da nota
     */
    public record DadosDoEmitente(String cnpj, String inscricaoEstadual, String razaoSocial,
            String nomeFantasia, RegimeTributario regime, String cnae, Endereco endereco,
            String email) {
    }

    /**
     * @param numero            texto, porque o endereço pode não ter número
     * @param complemento       opcional
     * @param codigoDoMunicipio o código do IBGE, com sete dígitos
     * @param municipio         o nome: o documento fiscal pede o nome e o código
     */
    public record Endereco(String logradouro, String numero, String complemento, String bairro,
            String codigoDoMunicipio, String municipio, Uf uf, String cep) {
    }
}

/**
 * Linha da tabela {@code emitente_fiscal}, com a conferência dos campos dentro.
 *
 * <p>As recusas dizem o campo e o motivo, e nunca o valor recebido: num negócio de uma pessoa só, o CNPJ
 * e o endereço são dela.
 */
@Entity
@Table(name = "emitente_fiscal")
class EmitenteFiscalEntity {

    /** O limite do leiaute do documento fiscal para nomes e para cada linha do endereço. */
    private static final int TAMANHO_DO_TEXTO = 60;
    private static final int TAMANHO_DO_EMAIL = 180;

    /** O que a digitação traz entre os caracteres: pontos, barras, traços e espaços. */
    private static final Pattern SEPARADORES = Pattern.compile("[\\s./-]");
    private static final Pattern CNPJ = Pattern.compile("[0-9A-Z]{12}[0-9]{2}");
    private static final Pattern INSCRICAO_ESTADUAL = Pattern.compile("[0-9]{2,14}");
    private static final Pattern SETE_DIGITOS = Pattern.compile("[0-9]{7}");
    private static final Pattern OITO_DIGITOS = Pattern.compile("[0-9]{8}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    @Id
    private UUID id;

    @TenantId
    @Column(name = "conta_id", nullable = false, updatable = false)
    private UUID contaId;

    @Version
    @Column(nullable = false)
    private Long versao;

    @Column(nullable = false)
    private String cnpj;

    @Column(name = "inscricao_estadual")
    private String inscricaoEstadual;

    @Column(name = "razao_social", nullable = false)
    private String razaoSocial;

    @Column(name = "nome_fantasia")
    private String nomeFantasia;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RegimeTributario regime;

    @Column(nullable = false)
    private String cnae;

    @Column(nullable = false)
    private String logradouro;

    @Column(nullable = false)
    private String numero;

    private String complemento;

    @Column(nullable = false)
    private String bairro;

    @Column(name = "codigo_municipio", nullable = false)
    private String codigoDoMunicipio;

    @Column(nullable = false)
    private String municipio;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Uf uf;

    @Column(nullable = false)
    private String cep;

    @Column(nullable = false)
    private String email;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    protected EmitenteFiscalEntity() {
        // exigido pelo JPA
    }

    EmitenteFiscalEntity(UUID id, Instant criadoEm) {
        this.id = Objects.requireNonNull(id, "id do emitente nao pode ser nulo");
        this.criadoEm = Objects.requireNonNull(criadoEm, "criadoEm nao pode ser nulo");
    }

    /** Troca o cadastro inteiro. A transação desfaz a troca pela metade quando um campo é recusado. */
    void definir(EmitenteFiscalService.DadosDoEmitente dados, Instant instante) {
        this.cnpj = exigirCnpj(dados.cnpj());
        this.inscricaoEstadual = inscricaoEstadual(dados.inscricaoEstadual());
        this.razaoSocial = exigirTexto(dados.razaoSocial(), "a razão social", "razão social");
        this.nomeFantasia = textoOpcional(dados.nomeFantasia(), "nome fantasia");
        this.regime = exigir(dados.regime(), "o regime tributário");
        this.cnae = exigirDigitos(dados.cnae(), SETE_DIGITOS, "o CNAE",
                "O CNAE da atividade principal tem 7 dígitos.");

        EmitenteFiscalService.Endereco endereco = exigir(dados.endereco(), "o endereço");
        this.logradouro = exigirTexto(endereco.logradouro(), "o logradouro", "logradouro");
        this.numero = exigirTexto(endereco.numero(), "o número do endereço, ou S/N",
                "número do endereço");
        this.complemento = textoOpcional(endereco.complemento(), "complemento do endereço");
        this.bairro = exigirTexto(endereco.bairro(), "o bairro", "bairro");
        this.municipio = exigirTexto(endereco.municipio(), "o município", "município");
        this.uf = exigir(endereco.uf(), "o estado");
        this.codigoDoMunicipio = exigirDigitos(endereco.codigoDoMunicipio(), SETE_DIGITOS,
                "o código do município", "O código do município no IBGE tem 7 dígitos.");
        if (!uf.temOMunicipio(codigoDoMunicipio)) {
            throw new IllegalArgumentException(
                    "O código do município não é do estado " + uf + ".");
        }
        this.cep = exigirDigitos(endereco.cep(), OITO_DIGITOS, "o CEP", "O CEP tem 8 dígitos.");

        this.email = exigirEmail(dados.email());
        this.atualizadoEm = Objects.requireNonNull(instante, "instante nao pode ser nulo");
    }

    EmitenteFiscalService.DadosDoEmitente paraDados() {
        return new EmitenteFiscalService.DadosDoEmitente(cnpj, inscricaoEstadual, razaoSocial,
                nomeFantasia, regime, cnae,
                new EmitenteFiscalService.Endereco(logradouro, numero, complemento, bairro,
                        codigoDoMunicipio, municipio, uf, cep),
                email);
    }

    UUID getId() {
        return id;
    }

    /** Existe para o teste de isolamento poder afirmar de que Conta a linha é. */
    ContaId getContaId() {
        return ContaId.de(contaId);
    }

    Instant getCriadoEm() {
        return criadoEm;
    }

    Instant getAtualizadoEm() {
        return atualizadoEm;
    }

    private static String exigirCnpj(String digitado) {
        String caracteres = semSeparadores(digitado, "o CNPJ").toUpperCase(Locale.ROOT);
        if (!CNPJ.matcher(caracteres).matches()) {
            throw new IllegalArgumentException(
                    "O CNPJ tem 14 caracteres, 12 letras ou números e 2 dígitos.");
        }
        if (!DigitosVerificadores.conferemNoCnpj(caracteres)) {
            throw new IllegalArgumentException(
                    "O CNPJ não confere com os dígitos verificadores.");
        }
        return caracteres;
    }

    /**
     * Confere só o formato. Cada estado tem uma conta própria para os dígitos da inscrição, e quem a
     * confere é a secretaria da Fazenda, na emissão.
     */
    private static String inscricaoEstadual(String digitada) {
        if (digitada == null || digitada.isBlank()) {
            return null;
        }
        String digitos = SEPARADORES.matcher(digitada).replaceAll("");
        if (!INSCRICAO_ESTADUAL.matcher(digitos).matches()) {
            throw new IllegalArgumentException("A inscrição estadual tem de 2 a 14 dígitos; sem"
                    + " inscrição, deixe o campo em branco.");
        }
        return digitos;
    }

    private static String exigirDigitos(String digitado, Pattern formato, String campo,
            String recusa) {
        String digitos = semSeparadores(digitado, campo);
        if (!formato.matcher(digitos).matches()) {
            throw new IllegalArgumentException(recusa);
        }
        return digitos;
    }

    private static String exigirEmail(String digitado) {
        String email = exigirPreenchido(digitado, "o e-mail");
        LimiteDeTexto.exigirAte(email, TAMANHO_DO_EMAIL, "e-mail");
        if (!EMAIL.matcher(email).matches()) {
            throw new IllegalArgumentException(
                    "O e-mail tem um nome, a arroba e o domínio, sem espaços.");
        }
        return email;
    }

    private static String semSeparadores(String digitado, String campo) {
        return SEPARADORES.matcher(exigirPreenchido(digitado, campo)).replaceAll("");
    }

    private static String exigirTexto(String digitado, String campo, String nomeDoLimite) {
        return LimiteDeTexto.exigirAte(exigirPreenchido(digitado, campo), TAMANHO_DO_TEXTO,
                nomeDoLimite);
    }

    /** O campo vazio tem uma representação só: ausente. Nunca a string vazia. */
    private static String textoOpcional(String digitado, String nomeDoLimite) {
        if (digitado == null || digitado.isBlank()) {
            return null;
        }
        return LimiteDeTexto.exigirAte(digitado.trim(), TAMANHO_DO_TEXTO, nomeDoLimite);
    }

    private static String exigirPreenchido(String digitado, String campo) {
        if (digitado == null || digitado.isBlank()) {
            throw new IllegalArgumentException("Informe " + campo + ".");
        }
        return digitado.trim();
    }

    private static <T> T exigir(T valor, String campo) {
        if (valor == null) {
            throw new IllegalArgumentException("Informe " + campo + ".");
        }
        return valor;
    }
}

/**
 * Repositório do slice, filtrado por Conta pelo {@code @TenantId} em toda consulta. Não escreva
 * {@code WHERE conta_id} à mão, e não use query nativa: o filtro do Hibernate não alcança SQL nativo.
 */
interface EmitenteFiscalRepository extends JpaRepository<EmitenteFiscalEntity, UUID> {

    /** Sem parâmetro porque a Conta tem um só: o filtro do tenant já escolhe a linha. */
    @Query("select e from EmitenteFiscalEntity e")
    Optional<EmitenteFiscalEntity> buscarDaConta();
}
