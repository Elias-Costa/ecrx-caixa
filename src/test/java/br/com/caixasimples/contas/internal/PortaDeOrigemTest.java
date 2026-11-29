package br.com.caixasimples.contas.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.catalina.Globals;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * A porta de origem lida da requisição, sem servidor: a marca de proxy confiável é a que o servidor
 * põe quando quem se conectou é o proxy. A prova com o servidor de verdade, que é quem põe a marca,
 * está em {@code RegistroDeAcessoNaBordaTest}.
 */
class PortaDeOrigemTest {

    @Test
    @DisplayName("vinda do proxy, vale a porta que ele escreveu no cabeçalho")
    void doProxy() {
        MockHttpServletRequest requisicao = doProxy("51234");

        assertThat(PortaDeOrigem.da(requisicao)).isEqualTo(51234);
    }

    @Test
    @DisplayName("vinda do proxy sem o cabeçalho, a porta é desconhecida, e não a da conexão com o proxy")
    void doProxySemCabecalho() {
        MockHttpServletRequest requisicao = doProxy(null);

        assertThat(PortaDeOrigem.da(requisicao)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "65536", "70000", "123456", "-1", "12a", "1 2", " 80", "+80",
        "١٢٣"})
    @DisplayName("vinda do proxy, o que não é porta de 1 a 65535 fica como porta desconhecida")
    void doProxyComValorQueNaoEPorta(String valor) {
        MockHttpServletRequest requisicao = doProxy(valor);

        assertThat(PortaDeOrigem.da(requisicao)).isNull();
    }

    @Test
    @DisplayName("os extremos 1 e 65535 valem")
    void extremos() {
        assertThat(PortaDeOrigem.da(doProxy("1"))).isEqualTo(1);
        assertThat(PortaDeOrigem.da(doProxy("65535"))).isEqualTo(65535);
    }

    @Test
    @DisplayName("fora do proxy, o cabeçalho é do próprio cliente e não vale; vale a porta da conexão")
    void foraDoProxy() {
        MockHttpServletRequest requisicao = new MockHttpServletRequest();
        requisicao.setRemotePort(40123);
        requisicao.addHeader(PortaDeOrigem.CABECALHO, "4444");

        assertThat(PortaDeOrigem.da(requisicao)).isEqualTo(40123);
    }

    private static MockHttpServletRequest doProxy(String cabecalho) {
        MockHttpServletRequest requisicao = new MockHttpServletRequest();
        requisicao.setRemotePort(39001);
        requisicao.setAttribute(Globals.REQUEST_FORWARDED_ATTRIBUTE, Boolean.TRUE);
        if (cabecalho != null) {
            requisicao.addHeader(PortaDeOrigem.CABECALHO, cabecalho);
        }
        return requisicao;
    }
}
