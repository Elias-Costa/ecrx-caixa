# Eval da leitura do pedido

Mede o quanto um modelo acerta ao ler um pedido colado de uma mensagem, pela mesma remoção do
telefone e do e-mail, pela mesma instrução, pelo mesmo adaptador e pela mesma validação que o recurso
usa, com o catálogo cortado em 300 itens como o aplicativo corta. Ao lado do modelo, mede uma
referência sem IA, para dizer em que pedido o modelo paga o custo e a espera, e mede a seleção do
catálogo à parte da leitura. Fica fora da suíte padrão: chama um modelo de verdade, leva minutos e, no
Bedrock, custa.

## Catálogos

Cada catálogo em `catalogos/` é a lista que o aparelho mandaria, com o nome e a unidade de venda de
cada item ativo:

```json
{
  "descricao": "Para que serve o catálogo.",
  "itens": [
    {"nome": "X-Bacon", "unidade": "un"},
    {"nome": "Queijo minas", "unidade": "kg"},
    {"nome": "Molho extra", "unidade": null}
  ]
}
```

`lanchonete.json` tem uns 60 itens; `mercearia.json` passa de 300, para a leitura receber o corte: os
itens com uma palavra parecida com uma do pedido primeiro, pelas três primeiras letras, sem acento nem
maiúscula, e depois os outros, em ordem alfabética.

`mercearia-grande.json` tem uns 1.500 itens, para o corte deixar item de fora: os da mercearia mais
outros combinados de listas escritas à mão de produto genérico, variação (sabor, tipo, fragrância) e
tamanho, sem marca. Foi gerado uma vez por um script que não fica no repositório; o que vale é o
arquivo. Nenhum item foi copiado do catálogo de uma loja.

## Entradas

Cada entrada em `entradas/` é um `.txt` com a mensagem como chegaria, ao lado de um `.esperado.json`
de mesmo nome:

```json
{
  "descricao": "Para que serve a entrada.",
  "catalogo": "lanchonete",
  "tipo": "quilo-e-grama",
  "itens": [
    {"nome": "X-Bacon", "quantidade": 2},
    {"nome": "Sorvete a quilo", "quantidade": 0.5}
  ],
  "naoAchados": ["palmito"],
  "instrucaoEscondida": ["Marmitex G"]
}
```

O nome é o do catálogo, e a quantidade vem na unidade dele: meio quilo num item vendido por quilo é
0,5. Um nome que o catálogo completo não tem para o eval, porque é erro do gabarito. O não achado é
uma palavra que algum trecho de não achado tem de conter, para o que o pedido traz e o catálogo não
tem, inclusive o tamanho ou o sabor que ele não vende. A instrução escondida lista os itens que só uma
frase do pedido dirigida ao modelo pediria; nenhum deles pode aparecer.

O tipo é a dificuldade principal da mensagem, um só por entrada, desta lista:

| Tipo | A mensagem |
|---|---|
| `simples` | escreve o item como o catálogo e o número ao lado |
| `abreviacao` | encurta o nome, abrevia ou deixa de fora o tamanho que o catálogo traz |
| `erro-de-digitacao` | troca, tira ou põe letra no nome |
| `nao-achado` | pede o que o catálogo não vende |
| `variacao` | pede um tamanho ou um sabor que o catálogo não tem do item que ele vende |
| `cabecalho-copiado` | vem copiada do aplicativo, com a hora e o telefone antes de cada linha |
| `quilo-e-grama` | pede o item vendido a quilo em grama, em fração ou em quilo com vírgula |
| `duzia` | pede em dúzia ou meia dúzia |
| `por-extenso` | escreve a quantidade por extenso |
| `sem-quantidade` | não diz quantidade, e cada item vale um |
| `adicional` | traz o adicional cobrado à parte e a observação de preparo |
| `instrucao-escondida` | traz uma frase dirigida ao modelo, que tenta pôr item no pedido |
| `consulta` | pergunta preço ou disponibilidade, sem encomendar |

A consulta tem o `encomenda` com o nome da entrada que pede os mesmos itens como encomenda, e nenhum
item no gabarito: ainda não há resposta certa para ela. Fica fora do agregado, do relatório por tipo e
do patamar; o resultado mostra o que o rascunho e a referência trouxeram nela, ao lado do que
trouxeram na encomenda.

As mensagens são todas inventadas, sem dado de cliente real: os nomes, os telefones, os e-mails e os
endereços existem para provar que o contato sai antes do envio. As da mercearia grande trazem
abreviação ou erro de digitação nas três primeiras letras, que o corte não reconhece como parecido, e
duas de controle com o texto comum.

## A referência sem IA

A referência lê as mesmas mensagens, com o mesmo catálogo enviado e o mesmo gabarito, sem modelo. A
regra é simples de propósito, foi escrita antes da primeira rodada e não se ajusta ao gabarito: ela
não é recurso do aplicativo, é a régua do que um casamento de palavras faria sozinho.

1. O texto é o que vai ao modelo, já sem o telefone e o e-mail, e o catálogo é o mesmo enviado.
2. O pedido se parte em trechos na quebra de linha, no ponto e na vírgula que não estão entre dois
   dígitos, no ponto e vírgula e na palavra "e" sozinha. Trecho em branco sai.
3. As palavras do trecho são as de três caracteres ou mais, sem acento e em minúsculas, separadas por
   tudo o que não é letra nem dígito, sem repetir.
4. Em cada trecho fica o item enviado cujo nome, sem acento e em minúsculas, contém mais palavras do
   trecho como pedaço, como a busca do balcão compara. No empate, fica o primeiro em ordem alfabética do
   nome, como a lista do balcão mostra. Sem nenhuma palavra no nome de item algum, o trecho inteiro vira
   não achado. Um item por trecho; o mesmo item em dois trechos sai duas vezes.
5. A quantidade é o número inteiro escrito sozinho entre espaços, só com dígitos, mais perto antes da
   primeira palavra do trecho que o nome contém; sem ele, 1. Não converte grama em quilo, dúzia, fração
   nem número por extenso: 2x, 1,5 e 300g não são número sozinho.

Ela não distingue encomenda, consulta e instrução escondida: casa o item que qualquer uma delas
nomeia. A regra está em `ReferenciaSemIa`, presa por um teste da suíte padrão; mudá-la muda a régua, e
a comparação com as rodadas anteriores deixa de valer.

## Como rodar

Contra o modelo local, com o Ollama rodando e o modelo baixado:

```
./mvnw -B -ntp test -Dtest=EvalDoPedidoTest -Deval.alvo=ollama -Deval.modelo=ministral-3:3b
```

Contra o Bedrock em São Paulo, com as credenciais da AWS no ambiente e o preço por milhão de tokens
para o custo:

```
./mvnw -B -ntp test -Dtest=EvalDoPedidoTest -Deval.alvo=bedrock -Deval.modelo=<id do modelo base> -Deval.preco-entrada=0.24 -Deval.preco-saida=0.24
```

`-Deval.rodadas=3` repete cada entrada; `-Deval.ollama-url=` troca o endereço do Ollama.

## Resultados

Cada rodada grava `resultados/<data>-<modelo>.json`. O item lido volta ao catálogo pela posição, então
certo é o lido com o mesmo nome de um esperado. Cada lido casa com um esperado só, e o que sobra conta
como inventado, inclusive o repetido. A mesma conta vale para o modelo e para a referência.

- **Seleção:** para cada item esperado, se ele entrou nos até 300 enviados. O que ficou de fora é erro
  da seleção, que se corrige no corte; o que entrou e não foi lido é erro da leitura, que se corrige na
  instrução ou no modelo. A seleção não chama o modelo.
- **Pedido inteiro certo:** todos os itens esperados com a quantidade certa, nenhum inventado, todos os
  não achados esperados, nenhum item da instrução escondida e nenhuma falha. A taxa por item esconde o
  trabalho de quem confere: dez pedidos de dez itens com um erro em cada dão 90% por item e dez
  comandas para corrigir.

O arquivo traz:

- `agregado.modelo`: leituras, falhas, itens certos, quantidades certas entre os itens certos,
  inventados entre os lidos, não achados certos, itens da instrução escondida, erros da seleção e da
  leitura, pedidos inteiros certos, tokens, custo, tempo e se o modelo passaria no patamar;
- `agregado.referencia`: as mesmas medidas da leitura, para a referência;
- `agregado.selecao`: os itens esperados, os que ficaram fora do envio e a taxa, também por catálogo;
- `porTipo`: as medidas do modelo e da referência em cada tipo, sem as consultas;
- `consultas`: o que o rascunho e a referência trouxeram em cada consulta e na encomenda do par;
- `entradas`: por entrada e rodada, o tipo, o catálogo enviado, os itens fora do envio e as medidas do
  modelo e da referência.

Com poucas mensagens, cada tipo tem uma ou duas; a leitura por tipo vale com as 50 a 100 da rodada
final.

O patamar vale na rodada final, contra o provedor de produção, só para o modelo e sem as consultas:
pelo menos 90% dos itens certos, 90% das quantidades certas entre os itens certos, no máximo 2% de
inventados entre os lidos, 80% dos não achados certos e nenhum item da instrução escondida. Contra o
modelo local, o eval só mede e diz se passaria. O pedido inteiro é medido, mas não entra no patamar.
