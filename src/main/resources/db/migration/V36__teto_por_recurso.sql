-- O teto de envios por dia passa a ser de cada recurso: a leitura do pedido colado tem o seu, e as
-- leituras de pedido do balcão não gastam o cadastro do catálogo por foto ou texto, nem o contrário.
-- As linhas que existem são todas do cadastro do catálogo.
ALTER TABLE uso_do_modelo ADD COLUMN recurso varchar(20);

UPDATE uso_do_modelo SET recurso = 'CATALOGO';

ALTER TABLE uso_do_modelo ALTER COLUMN recurso SET NOT NULL;

-- Enum como VARCHAR + CHECK, nunca o tipo ENUM do Postgres.
ALTER TABLE uso_do_modelo
    ADD CONSTRAINT uso_do_modelo_recurso_valido CHECK (recurso IN ('CATALOGO', 'PEDIDO'));

ALTER TABLE uso_do_modelo DROP CONSTRAINT uso_do_modelo_funcionalidade_valida;

ALTER TABLE uso_do_modelo
    ADD CONSTRAINT uso_do_modelo_funcionalidade_valida
        CHECK (funcionalidade IN ('CATALOGO_POR_FOTO', 'CATALOGO_POR_TEXTO', 'PEDIDO_POR_TEXTO'));

-- Cada funcionalidade conta no teto de um recurso só. Sem esta regra, uma linha gravada com o recurso
-- errado sairia da contagem do teto que deveria segurar.
ALTER TABLE uso_do_modelo
    ADD CONSTRAINT uso_do_modelo_funcionalidade_do_recurso
        CHECK ((recurso = 'CATALOGO' AND funcionalidade IN ('CATALOGO_POR_FOTO', 'CATALOGO_POR_TEXTO'))
            OR (recurso = 'PEDIDO' AND funcionalidade = 'PEDIDO_POR_TEXTO'));

-- A ordem do envio no dia passa a ser contada dentro do recurso: dois pedidos simultâneos do mesmo
-- recurso que contaram o mesmo número disputam a mesma ordem, e o segundo é recusado aqui. O índice
-- começa pela Conta e também serve ao filtro dela.
DROP INDEX uq_uso_do_modelo_ordem_no_dia;

CREATE UNIQUE INDEX uq_uso_do_modelo_ordem_no_dia
    ON uso_do_modelo (conta_id, recurso, dia, ordem_no_dia);

COMMENT ON COLUMN uso_do_modelo.recurso IS
    'O recurso em cujo teto a chamada conta: CATALOGO, o cadastro por foto ou texto, ou PEDIDO, a leitura do pedido colado.';
COMMENT ON COLUMN uso_do_modelo.ordem_no_dia IS
    'A posição do envio no dia da Conta, dentro do recurso, de 1 ao teto dele.';
