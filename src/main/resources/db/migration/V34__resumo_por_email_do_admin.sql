-- Cada administrador escolhe se recebe por e-mail o resumo de cada caixa fechado. O resumo é e-mail
-- de serviço, mas quem não o quer precisa de um jeito de parar sem pedir a ninguém. A escolha é de
-- cada pessoa, e não da Conta: um sócio pode querer o resumo e o outro não.
--
-- Começa ligada em todo usuário, o que mantém o envio de hoje a todos os administradores ativos. No
-- operador ela não tem efeito: o operador nunca recebe o resumo, que traz o que a tela não mostra a
-- ele.
ALTER TABLE usuario
    ADD COLUMN recebe_resumo boolean NOT NULL DEFAULT true;

COMMENT ON COLUMN usuario.recebe_resumo IS
    'Se o administrador recebe por e-mail o resumo de cada caixa fechado; ele mesmo desliga em Minha conta.';
