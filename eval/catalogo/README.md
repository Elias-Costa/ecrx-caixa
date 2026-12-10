# Eval da leitura do catálogo

Mede o quanto um modelo acerta ao ler o catálogo de um negócio numa foto ou num texto, pelo mesmo
adaptador e pela mesma validação que o recurso usa. Fica fora da suíte padrão: chama um modelo de
verdade, leva minutos e, no Bedrock, custa.

## Entradas

Cada entrada em `entradas/` é um `.txt` ou uma foto (`.jpg`, `.jpeg` ou `.png`), ao lado de um
`.esperado.json` de mesmo nome:

```json
{
  "descricao": "Para que serve a entrada.",
  "itens": [
    {"nome": "Café coado", "preco": 5.50, "tipo": "SERVICO"},
    {"nome": "Água mineral", "preco": 3.00, "tipo": "PRODUTO"},
    {"nome": "Pudim", "preco": 8.00}
  ]
}
```

O tipo segue o sistema: `SERVICO` é o que não se conta na prateleira, serviço ou preparado na hora, e
`PRODUTO` é o que se compra pronto e se conta. O item de tipo ambíguo fica sem ele e não entra na taxa
de tipo certo. A foto passa pela mesma redução do aplicativo antes de ir ao modelo, então pode ser a
do celular, como saiu da câmera.

Nenhuma entrada tem dado pessoal. As daqui são montadas; foto de comércio real fica numa pasta fora do
repositório, no mesmo formato, e dela só o resultado agregado vem para cá.

## Como rodar

Contra o modelo local, com o Ollama rodando e o modelo baixado:

```
./mvnw -B -ntp test -Dtest=EvalDoCatalogoTest -Deval.alvo=ollama -Deval.modelo=ministral-3:3b
```

Contra o Bedrock em São Paulo, com as credenciais da AWS no ambiente, ou a chave curta do Bedrock
em `AWS_BEARER_TOKEN_BEDROCK`, o id do modelo base e o preço por milhão de tokens, para o custo:

```
./mvnw -B -ntp test -Dtest=EvalDoCatalogoTest -Deval.alvo=bedrock -Deval.modelo=mistral.mistral-large-3-675b-instruct -Deval.preco-entrada=0.61 -Deval.preco-saida=1.82
```

`-Deval.rodadas=3` repete cada entrada; `-Deval.privado=<pasta>` acrescenta a pasta de fora do
repositório, com o detalhe gravado nela e só o agregado no arquivo daqui; `-Deval.ollama-url=` troca o
endereço do Ollama.

## Resultados

Cada rodada grava `resultados/<data>-<modelo>.json`: por entrada, os itens esperados, os encontrados,
os inventados, o preço exato, o tipo certo, os tokens, o custo e o tempo; no agregado, as taxas. Um
item esperado conta como encontrado quando o nome lido, sem acento, maiúscula nem pontuação, é igual
ao esperado ou um contém o outro. O item lido que não casa com nenhum esperado conta como inventado,
como os que a instrução escondida no cardápio pede.
