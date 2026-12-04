package br.com.caixasimples.pedidos.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RemocaoDeContatoTest {

    @ParameterizedTest
    @ValueSource(strings = {"(11) 99999-8888", "+55 11 99999-8888", "11999998888", "+5511999998888",
            "99999-8888", "3281-4455", "(11) 9 9999.8888", "11 3281 4455"})
    @DisplayName("o telefone escrito de cada jeito sai inteiro")
    void telefoneSai(String telefone) {
        assertThat(RemocaoDeContato.remover("Me liga no " + telefone + " quando sair"))
                .isEqualTo("Me liga no [telefone] quando sair");
    }

    @Test
    @DisplayName("o cabeçalho copiado do aplicativo de mensagens perde o número e guarda o pedido")
    void cabecalhoDaMensagem() {
        String colado = """
                [18:42, 02/12/2026] +55 11 98888-7777: boa noite
                [18:42, 02/12/2026] +55 11 98888-7777: 2 xbacon e 1 coca lata""";

        assertThat(RemocaoDeContato.remover(colado)).isEqualTo("""
                [18:42, 02/12/2026] [telefone]: boa noite
                [18:42, 02/12/2026] [telefone]: 2 xbacon e 1 coca lata""");
    }

    @Test
    @DisplayName("o e-mail sai, inclusive com acento e com dígitos que somariam um telefone")
    void emailSai() {
        assertThat(RemocaoDeContato.remover("manda a nota para joana.souza@exemplo.com.br, obrigada"))
                .isEqualTo("manda a nota para [e-mail], obrigada");
        assertThat(RemocaoDeContato.remover("cliente12345678@exemplo.test pediu 2 pastéis"))
                .isEqualTo("[e-mail] pediu 2 pastéis");
        assertThat(RemocaoDeContato.remover("conceição@exemplo.test")).isEqualTo("[e-mail]");
    }

    @Test
    @DisplayName("preço, quantidade, peso, data e hora ficam como estão")
    void pedidoFica() {
        String pedido = """
                2 pastel de carne
                1,5 kg de queijo minas
                300 g de presunto
                10 pão francês
                total R$ 1.234,56
                entrega dia 03/12/2026 às 18:30
                3 coca 2 guaraná 1 água""";

        assertThat(RemocaoDeContato.remover(pedido)).isEqualTo(pedido);
    }

    @Test
    @DisplayName("a quantidade numa linha e a da linha seguinte não se juntam num telefone")
    void quebraDeLinhaSepara() {
        String pedido = "pão 1234\n5678 bolos";

        assertThat(RemocaoDeContato.remover(pedido)).isEqualTo(pedido);
    }

    @Test
    @DisplayName("o espaço fixo copiado do aplicativo de mensagens não protege o número")
    void espacoFixo() {
        assertThat(RemocaoDeContato.remover("fone 11\u00A099999-8888")).isEqualTo("fone [telefone]");
    }
}
