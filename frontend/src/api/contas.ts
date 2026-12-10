import { chamarApi, TEMPO_LIMITE_LONGO } from './cliente'
import type {
  Identidade, Perfil, Plano, RecursoDoPlano, SituacaoDoPlano,
} from '../sessao/Identidade'

export type UsuarioDaConta = {
  id: string
  nome: string
  perfil: Perfil
  ativo: boolean
  /**
   * Só no inativo: o login ficou porque o registro de remoções estava fora do ar na inativação, e
   * o administrador a conclui.
   */
  loginGuardado?: boolean
}

export type NovoUsuario = {
  nome: string
  perfil: Perfil
  email: string
  senha: string
}

export type TipoDeChavePix = 'CPF' | 'CNPJ' | 'TELEFONE' | 'EMAIL' | 'ALEATORIA'

/** Todas as rotas de mudança respondem a configuração inteira. */
export type ConfiguracaoDaConta = {
  nomeNegocio: string
  estoqueHabilitado: boolean
  /** Se já houve movimento de estoque, que impede desligar o controle. */
  estoqueComMovimentos: boolean
  nsuObrigatorio: boolean
  /** Os três faltam juntos, enquanto a Conta não tem chave Pix. */
  tipoDaChavePix?: TipoDeChavePix
  chavePix?: string
  cidadePix?: string
}

/**
 * O cadastro de quem entrou, lido na hora e nunca guardado no aparelho. Se recebe cada resumo por
 * e-mail, o do caixa fechado e o da semana, só vem para o administrador, o único que os recebe.
 */
export type MeusDados = {
  nome: string
  email: string
  perfil: Perfil
  recebeResumo?: boolean
  /** O servidor de antes do resumo da semana não manda este campo. */
  recebeResumoSemanal?: boolean
}

export type TipoDePedido = 'ADESAO' | 'RENOVACAO'

/**
 * Um pedido que a Conta pode fazer hoje, com o valor de hoje. As datas vêm como AAAA-MM-DD; o fim
 * é exclusive, o próprio vencimento. Na adesão não há período: ele começa quando o código é
 * aplicado.
 */
export type PropostaDePlano = {
  tipo: TipoDePedido
  plano: Plano
  valor: number
  periodoInicio?: string
  periodoFim?: string
}

export type PedidoDePlano = PropostaDePlano & {
  id: string
  situacao: 'ABERTO' | 'APLICADO' | 'SUBSTITUIDO'
  criadoEm: string
}

export type EstadoDoPlano = {
  plano: Plano
  situacao: SituacaoDoPlano
  vencimento?: string
  /** O primeiro dia em só leitura, se o pagamento não chegar até lá. */
  inicioDaSuspensao?: string
  /** Se nenhum período foi pago ainda, e o vencimento é o fim do teste. */
  emTeste: boolean
  recursos: RecursoDoPlano[]
  mensalidadeCompleto: number
  propostas: PropostaDePlano[]
  pedidoAberto?: PedidoDePlano
}

export const contas = {
  usuarios: () => chamarApi<UsuarioDaConta[]>('/api/usuarios'),
  criarUsuario: (dados: NovoUsuario) =>
    chamarApi<{ id: string }>('/api/usuarios', { metodo: 'POST', corpo: dados, tempoLimite: TEMPO_LIMITE_LONGO }),
  /** Com o registro de remoções fora do ar, o acesso termina e o login fica: `loginRemovido` falso. */
  inativarUsuario: (id: string) =>
    chamarApi<{ loginRemovido: boolean }>(`/api/usuarios/${id}/inativar`, { metodo: 'POST' }),
  anonimizarUsuario: (id: string) =>
    chamarApi<void>(`/api/usuarios/${id}/anonimizar`, { metodo: 'POST' }),
  /** O histórico de vendas e de caixas do Usuário passa a mostrar o nome corrigido. */
  corrigirNomeDoUsuario: (id: string, nome: string) =>
    chamarApi<void>(`/api/usuarios/${id}/nome`, { metodo: 'PUT', corpo: { nome } }),
  /** A senha nova é provisória: o operador a troca na próxima entrada. */
  redefinirSenha: (id: string, senha: string) =>
    chamarApi<void>(`/api/usuarios/${id}/redefinir-senha`, {
      metodo: 'POST', corpo: { senha }, tempoLimite: TEMPO_LIMITE_LONGO,
    }),
  /**
   * O token deste aparelho volta no corpo: o do cabeçalho de renovação saiu antes da troca, com a
   * versão de acesso anterior, e já não vale.
   */
  trocarSenha: (senhaAtual: string, senhaNova: string) =>
    chamarApi<{ token: string }>('/api/auth/senha', {
      metodo: 'POST', corpo: { senhaAtual, senhaNova }, tempoLimite: TEMPO_LIMITE_LONGO,
    }),
  sairDeTodosOsAparelhos: () => chamarApi<void>('/api/auth/sair-de-todos', { metodo: 'POST' }),
  meusDados: () => chamarApi<MeusDados>('/api/auth/meus-dados'),
  /** Os aparelhos seguem dentro: o token não leva o e-mail, e só o próximo login usa o novo. */
  trocarEmail: (senhaAtual: string, emailNovo: string) =>
    chamarApi<void>('/api/auth/email', { metodo: 'POST', corpo: { senhaAtual, emailNovo } }),
  /** Só do administrador que pede: cada um escolhe o seu. */
  definirResumoPorEmail: (receber: boolean) =>
    chamarApi<void>('/api/auth/resumo-por-email', { metodo: 'PUT', corpo: { receber } }),
  /** O da semana é outra escolha, que não mexe na do caixa. */
  definirResumoSemanalPorEmail: (receber: boolean) =>
    chamarApi<void>('/api/auth/resumo-semanal-por-email', { metodo: 'PUT', corpo: { receber } }),
  /** A versão é a que a tela mostrou; o servidor recusa com 409 a que não é a vigente. */
  aceitarTermos: (versao: string) =>
    chamarApi<void>('/api/conta/termos', { metodo: 'POST', corpo: { versao } }),
  configuracao: () => chamarApi<ConfiguracaoDaConta>('/api/conta/configuracao'),
  definirEstoque: (estoqueHabilitado: boolean) =>
    chamarApi<ConfiguracaoDaConta>('/api/conta/configuracao', {
      metodo: 'PUT', corpo: { estoqueHabilitado },
    }),
  definirNsu: (nsuObrigatorio: boolean) =>
    chamarApi<ConfiguracaoDaConta>('/api/conta/configuracao/nsu', {
      metodo: 'PUT', corpo: { nsuObrigatorio },
    }),
  corrigirNomeDoNegocio: (nomeNegocio: string) =>
    chamarApi<ConfiguracaoDaConta>('/api/conta/configuracao/nome-do-negocio', {
      metodo: 'PUT', corpo: { nomeNegocio },
    }),
  /**
   * Cadastra ou troca a chave Pix do QR do Pix manual, com a cidade do recebedor. Pede a senha atual,
   * porque a chave decide para onde vai o dinheiro; a errada responde 400 e conta na contenção.
   */
  definirChavePix: (senhaAtual: string, tipo: TipoDeChavePix, chave: string, cidade: string) =>
    chamarApi<ConfiguracaoDaConta>('/api/conta/configuracao/chave-pix', {
      metodo: 'PUT', corpo: { senhaAtual, tipo, chave, cidade },
    }),
  /** Tira a chave e a cidade juntas: o Pix manual continua, sem QR. */
  tirarChavePix: (senhaAtual: string) =>
    chamarApi<ConfiguracaoDaConta>('/api/conta/configuracao/chave-pix', {
      metodo: 'PUT', corpo: { senhaAtual, tipo: null, chave: '', cidade: null },
    }),
  /** Quem está operando, relido depois de uma mudança que o menu precisa refletir. */
  identidade: () => chamarApi<Identidade>('/api/auth/eu'),
  plano: () => chamarApi<EstadoDoPlano>('/api/conta/plano'),
  pedirPlano: (plano: Plano) =>
    chamarApi<PedidoDePlano>('/api/conta/plano/pedidos', { metodo: 'POST', corpo: { plano } }),
  aplicarCodigo: (pedidoId: string, codigo: string) =>
    chamarApi<EstadoDoPlano>(`/api/conta/plano/pedidos/${pedidoId}/codigo`, {
      metodo: 'POST', corpo: { codigo },
    }),
}
