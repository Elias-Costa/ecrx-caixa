package br.com.caixasimples.contas.internal;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.catalina.Globals;

/**
 * A porta lógica de origem de quem fez a requisição, que o registro de acesso guarda ao lado do IP:
 * com o IPv4 compartilhado entre muitos clientes de uma operadora, só a porta individualiza o acesso.
 *
 * <p>Atrás do proxy, a conexão que chega à aplicação é a do proxy, com a porta dele. Por isso o proxy
 * escreve no cabeçalho {@value #CABECALHO} a porta de quem se conectou a ele, por cima do valor que o
 * cliente tenha mandado. A aplicação só lê esse cabeçalho quando o servidor marcou a requisição como
 * vinda de um proxy confiável, a mesma regra que decide se o {@code X-Forwarded-For} vale: de qualquer
 * outra origem, o cabeçalho seria um valor escrito pelo próprio cliente. Fora do proxy, quem se conectou
 * é o próprio cliente, e vale a porta da conexão.
 *
 * <p>O cabeçalho não é o {@code X-Forwarded-Port}, que o servidor lê como a porta em que ele próprio foi
 * chamado. Um valor que não seja uma porta, de 1 a 65535, fica como porta desconhecida.
 */
public final class PortaDeOrigem {

    public static final String CABECALHO = "X-Ecrx-Caixa-Porta-De-Origem";

    private static final int MAIOR_PORTA = 65535;

    private PortaDeOrigem() {
    }

    /** @return a porta, ou nula quando o proxy não a informou ou informou algo que não é porta */
    public static Integer da(HttpServletRequest requisicao) {
        if (!Boolean.TRUE.equals(requisicao.getAttribute(Globals.REQUEST_FORWARDED_ATTRIBUTE))) {
            return requisicao.getRemotePort();
        }
        return porta(requisicao.getHeader(CABECALHO));
    }

    /** Só algarismos de 0 a 9: o {@code Integer.parseInt} aceitaria também os de outras escritas. */
    private static Integer porta(String valor) {
        if (valor == null || valor.isEmpty() || valor.length() > 5) {
            return null;
        }
        for (int i = 0; i < valor.length(); i++) {
            char c = valor.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
        }
        int porta = Integer.parseInt(valor);
        return porta >= 1 && porta <= MAIOR_PORTA ? porta : null;
    }
}
