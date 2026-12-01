-- Uma linha por chamada ao modelo de linguagem, por Conta: o que ela custou e quanto demorou, para o
-- teto de envios por dia e para medir o recurso. Nunca guarda o que foi enviado nem o que voltou: nem a
-- foto, nem o texto, nem os itens lidos, nem quem pediu.
CREATE TABLE uso_do_modelo (
    id                 uuid           PRIMARY KEY,
    conta_id           uuid           NOT NULL REFERENCES conta (id),
    funcionalidade     varchar(40)    NOT NULL,
    modelo             varchar(200)   NOT NULL,
    dia                date           NOT NULL,
    ordem_no_dia       integer        NOT NULL,
    resultado          varchar(20),
    itens              integer,
    tokens_de_entrada  integer,
    tokens_de_saida    integer,
    custo_em_dolar     numeric(14, 6),
    latencia_ms        integer,
    criado_em          timestamptz    NOT NULL,
    -- Enum como VARCHAR + CHECK, nunca o tipo ENUM do Postgres.
    CONSTRAINT uso_do_modelo_funcionalidade_valida
        CHECK (funcionalidade IN ('CATALOGO_POR_FOTO', 'CATALOGO_POR_TEXTO')),
    -- Nulo enquanto a chamada está em andamento: a linha nasce antes dela, para reservar o envio.
    CONSTRAINT uso_do_modelo_resultado_valido
        CHECK (resultado IN ('RASCUNHO', 'TEMPO_ESGOTADO', 'FALHA_DO_PROVEDOR', 'FORA_DO_SCHEMA')),
    CONSTRAINT uso_do_modelo_ordem_positiva CHECK (ordem_no_dia > 0),
    CONSTRAINT uso_do_modelo_contagens_nao_negativas
        CHECK (coalesce(itens, 0) >= 0 AND coalesce(tokens_de_entrada, 0) >= 0
            AND coalesce(tokens_de_saida, 0) >= 0 AND coalesce(latencia_ms, 0) >= 0
            AND coalesce(custo_em_dolar, 0) >= 0)
);

-- Cada envio do dia tem uma ordem só na Conta: dois pedidos simultâneos que contaram o mesmo número
-- disputam a mesma ordem, e o segundo é recusado aqui. É o que segura o teto sem trava. O índice
-- começa pela Conta e também serve ao filtro dela.
CREATE UNIQUE INDEX uq_uso_do_modelo_ordem_no_dia
    ON uso_do_modelo (conta_id, dia, ordem_no_dia);

COMMENT ON TABLE uso_do_modelo IS
    'Metadado de cada chamada ao modelo de linguagem, por Conta, sem o conteúdo enviado nem o devolvido.';
COMMENT ON COLUMN uso_do_modelo.modelo IS
    'Provedor e id do modelo chamado, como ollama:ministral-3:3b.';
COMMENT ON COLUMN uso_do_modelo.dia IS
    'O dia do balcão em que a chamada começou, no fuso de referência; é o dia do teto.';
COMMENT ON COLUMN uso_do_modelo.ordem_no_dia IS
    'A posição do envio no dia da Conta, de 1 ao teto.';
COMMENT ON COLUMN uso_do_modelo.custo_em_dolar IS
    'Tokens vezes o preço configurado na época; nulo sem preço configurado, zero no modelo local.';
COMMENT ON COLUMN uso_do_modelo.latencia_ms IS
    'Quanto a chamada ao provedor levou, com sucesso ou não.';
