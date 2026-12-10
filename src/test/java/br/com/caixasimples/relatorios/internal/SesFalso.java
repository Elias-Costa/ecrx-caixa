package br.com.caixasimples.relatorios.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SendEmailResponse;

/**
 * O SES dos testes dos resumos por e-mail: grava cada pedido e, fora do ar ou para um endereço que
 * mandaram recusar, falha como o provedor falharia, com o endereço na mensagem.
 *
 * <p>O remetente e a troca do cliente são os mesmos nos dois testes, para eles dividirem o contexto do
 * Spring e o contêiner do banco.
 */
class SesFalso implements SesV2Client {

    static final String REMETENTE = "resumo@caixa.exemplo.test";

    private final List<SendEmailRequest> pedidos = new CopyOnWriteArrayList<>();

    private final Set<String> recusados = ConcurrentHashMap.newKeySet();

    private volatile boolean foraDoAr;

    @Override
    public SendEmailResponse sendEmail(SendEmailRequest pedido) {
        List<String> enderecos = pedido.destination().toAddresses();
        if (foraDoAr || enderecos.stream().anyMatch(recusados::contains)) {
            throw new IllegalStateException("SES recusou o envio para " + enderecos);
        }
        pedidos.add(pedido);
        return SendEmailResponse.builder().messageId(UUID.randomUUID().toString()).build();
    }

    List<SendEmailRequest> pedidos() {
        return new ArrayList<>(pedidos);
    }

    void ficarForaDoAr() {
        foraDoAr = true;
    }

    /** Recusa só este endereço; os outros continuam saindo. */
    void recusar(String endereco) {
        recusados.add(endereco);
    }

    void voltar() {
        foraDoAr = false;
        recusados.clear();
    }

    void limpar() {
        pedidos.clear();
    }

    @Override
    public String serviceName() {
        return "ses";
    }

    @Override
    public void close() {
    }

    static String assunto(SendEmailRequest pedido) {
        return pedido.content().simple().subject().data();
    }

    static String corpo(SendEmailRequest pedido) {
        return pedido.content().simple().body().text().data();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class NoContexto {

        @Bean
        @Primary
        SesFalso sesFalso() {
            return new SesFalso();
        }
    }
}
