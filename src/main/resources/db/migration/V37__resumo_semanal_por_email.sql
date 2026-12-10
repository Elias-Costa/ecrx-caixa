-- O resumo da semana, que sai por e-mail na segunda-feira a cada administrador que não o desligou: a
-- escolha de cada um e o registro do que já saiu.
--
-- A escolha é à parte da do resumo de cada caixa fechado: quem acha demais um e-mail por caixa pode ficar
-- só com o da semana. Começa ligada em todo usuário, menos em quem já tinha desligado o do caixa, que não
-- passa a receber outro e-mail sem pedir. No operador ela não tem efeito, como a outra.
ALTER TABLE usuario
    ADD COLUMN recebe_resumo_semanal boolean NOT NULL DEFAULT true;

UPDATE usuario SET recebe_resumo_semanal = false WHERE NOT recebe_resumo;

COMMENT ON COLUMN usuario.recebe_resumo_semanal IS
    'Se o administrador recebe por e-mail, na segunda-feira, o resumo da semana que terminou; ele mesmo desliga em Minha conta.';

-- Uma linha por administrador e semana, gravada depois que o provedor aceitou o e-mail. É ela que impede
-- o segundo envio depois de um reinício: o servidor tenta de hora em hora na segunda-feira e só manda a
-- quem ainda não tem a linha da semana. A linha só nasce; nada a altera.
CREATE TABLE envio_do_resumo_semanal (
    id          uuid         PRIMARY KEY,
    conta_id    uuid         NOT NULL REFERENCES conta (id),
    usuario_id  uuid         NOT NULL REFERENCES usuario (id),
    semana      date         NOT NULL,
    enviado_em  timestamptz  NOT NULL,
    -- A semana é dita pelo primeiro dia dela.
    CONSTRAINT envio_do_resumo_semanal_comeca_na_segunda
        CHECK (extract(isodow FROM semana) = 1)
);

-- O índice começa pela Conta e pela semana, que é como a pergunta chega: quem desta Conta já recebeu esta
-- semana.
CREATE UNIQUE INDEX uq_envio_do_resumo_semanal
    ON envio_do_resumo_semanal (conta_id, semana, usuario_id);

COMMENT ON TABLE envio_do_resumo_semanal IS
    'Quem já recebeu o resumo de cada semana, para o mesmo e-mail não sair duas vezes.';
COMMENT ON COLUMN envio_do_resumo_semanal.usuario_id IS
    'O administrador que recebeu.';
COMMENT ON COLUMN envio_do_resumo_semanal.semana IS
    'A segunda-feira em que a semana resumida começa, no dia do balcão.';
COMMENT ON COLUMN envio_do_resumo_semanal.enviado_em IS
    'Quando o provedor de e-mail aceitou o envio.';
