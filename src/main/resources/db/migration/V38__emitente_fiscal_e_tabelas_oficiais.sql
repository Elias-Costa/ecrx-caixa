-- A base da parte fiscal: quem emite a nota e as duas tabelas oficiais que classificam o que se vende.
-- Nada aqui emite documento: a nota, o certificado e a ligação com o provedor de emissão vêm depois.

-- O negócio como o documento fiscal o descreve. Um por Conta.
CREATE TABLE emitente_fiscal (
    id                  uuid         PRIMARY KEY,
    conta_id            uuid         NOT NULL REFERENCES conta (id),
    versao              bigint       NOT NULL,
    cnpj                varchar(14)  NOT NULL,
    inscricao_estadual  varchar(14),
    razao_social        varchar(60)  NOT NULL,
    nome_fantasia       varchar(60),
    regime              varchar(30)  NOT NULL,
    cnae                varchar(7)   NOT NULL,
    logradouro          varchar(60)  NOT NULL,
    numero              varchar(60)  NOT NULL,
    complemento         varchar(60),
    bairro              varchar(60)  NOT NULL,
    codigo_municipio    varchar(7)   NOT NULL,
    municipio           varchar(60)  NOT NULL,
    uf                  varchar(2)   NOT NULL,
    cep                 varchar(8)   NOT NULL,
    email               varchar(180) NOT NULL,
    criado_em           timestamptz  NOT NULL,
    atualizado_em       timestamptz  NOT NULL,
    -- Enum como VARCHAR + CHECK, nunca o tipo ENUM do Postgres.
    CONSTRAINT emitente_fiscal_regime_valido
        CHECK (regime IN ('SIMPLES_NACIONAL', 'SIMPLES_ACIMA_DO_SUBLIMITE', 'REGIME_NORMAL', 'MEI'))
);

-- Um emitente por Conta, e também o índice que sustenta o filtro dela. É ele que recusa o segundo de
-- dois cadastros simultâneos.
CREATE UNIQUE INDEX uq_emitente_fiscal_conta ON emitente_fiscal (conta_id);

COMMENT ON TABLE emitente_fiscal IS
    'Os dados do negócio que vão no documento fiscal. Não guarda certificado, senha nem código de segurança.';
COMMENT ON COLUMN emitente_fiscal.cnpj IS
    'Catorze caracteres, sem pontuação; os doze primeiros podem ter letras.';
COMMENT ON COLUMN emitente_fiscal.inscricao_estadual IS
    'Só dígitos; nula em quem não tem, como o prestador de serviço.';
COMMENT ON COLUMN emitente_fiscal.codigo_municipio IS
    'O código do IBGE, com sete dígitos; os dois primeiros são os do estado.';

-- As duas tabelas abaixo são referência da plataforma, como modelo_produto: publicadas pelo governo,
-- iguais para todo negócio, importadas de arquivo e nunca editadas por uma Conta. Por isso não têm
-- conta_id. O código que sai da tabela oficial ganha fim de vigência em vez de sumir, porque um produto
-- pode apontar para ele.

CREATE TABLE ncm (
    id               uuid          PRIMARY KEY,
    codigo           varchar(8)    NOT NULL,
    descricao        varchar(2000) NOT NULL,
    inicio_vigencia  date          NOT NULL,
    fim_vigencia     date,
    CONSTRAINT ncm_codigo_valido CHECK (codigo ~ '^[0-9]{2,8}$')
);

CREATE UNIQUE INDEX uq_ncm_codigo ON ncm (codigo);

COMMENT ON TABLE ncm IS
    'Nomenclatura Comum do Mercosul, com os capítulos e as posições. Só o código de oito dígitos classifica um produto.';
COMMENT ON COLUMN ncm.codigo IS
    'Sem os pontos: dois dígitos no capítulo, quatro na posição e oito no item.';
COMMENT ON COLUMN ncm.fim_vigencia IS
    'Nulo enquanto o código está em vigor.';

CREATE TABLE classificacao_tributaria (
    id               uuid          PRIMARY KEY,
    codigo           varchar(6)    NOT NULL,
    cst              varchar(3)    NOT NULL,
    descricao_cst    varchar(120)  NOT NULL,
    nome             varchar(300)  NOT NULL,
    descricao        varchar(2000) NOT NULL,
    reducao_ibs      numeric(5, 2) NOT NULL,
    reducao_cbs      numeric(5, 2) NOT NULL,
    vale_na_nfe      boolean       NOT NULL,
    vale_na_nfce     boolean       NOT NULL,
    vale_na_nfse     boolean       NOT NULL,
    inicio_vigencia  date          NOT NULL,
    fim_vigencia     date,
    publicada_em     date          NOT NULL,
    link_da_lei      varchar(300),
    -- O código começa pela situação tributária a que pertence.
    CONSTRAINT classificacao_tributaria_codigo_valido
        CHECK (codigo ~ '^[0-9]{6}$' AND left(codigo, 3) = cst),
    CONSTRAINT classificacao_tributaria_reducoes_validas
        CHECK (reducao_ibs BETWEEN 0 AND 100 AND reducao_cbs BETWEEN 0 AND 100)
);

CREATE UNIQUE INDEX uq_classificacao_tributaria_codigo ON classificacao_tributaria (codigo);

COMMENT ON TABLE classificacao_tributaria IS
    'Tabela oficial de situação (CST) e classificação (cClassTrib) tributária do IBS e da CBS.';
COMMENT ON COLUMN classificacao_tributaria.reducao_ibs IS
    'Quanto a alíquota do IBS diminui, em por cento: 0 é a alíquota cheia, 100 é alíquota zero.';
COMMENT ON COLUMN classificacao_tributaria.reducao_cbs IS
    'Quanto a alíquota da CBS diminui, em por cento.';
COMMENT ON COLUMN classificacao_tributaria.publicada_em IS
    'A data de publicação que a tabela oficial traz em cada linha.';
