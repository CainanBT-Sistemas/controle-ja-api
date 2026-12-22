# API do extrato de transações

As rotas exigem autenticação com `Authorization: Bearer <token>` e consultam os dados do titular autenticado.

## GET /controle_ja_api/v1/transactions/page

| Parâmetro | Formato e regra |
|---|---|
| `start`, `end` | Obrigatórios, inteiros em epoch Unix de milissegundos. O intervalo é inclusivo. |
| `limit` | Inteiro de 1 a 100. Padrão 50. |
| `cursor` | Opcional na primeira requisição. Nas seguintes, enviar o `nextCursor` recebido. |
| `q` | Trecho literal do nome, sem distinguir maiúsculas de minúsculas. |
| `type` | Um valor exato de `TransactionType`, como `DESPESA` ou `TRANSFERENCIA_SAIDA`. |
| `categoryIds` | UUIDs separados por vírgula. Itens sem categoria também passam pelo filtro. |
| `accountIds` | UUIDs separados por vírgula. Uma transferência pareada corresponde à conta de qualquer um de seus lados. |

Os filtros são opcionais e são aplicados antes do limite. O cursor é opaco e vinculado ao titular, ao intervalo e aos filtros. Cursor inválido ou de outra consulta, período invertido e limite fora da faixa retornam `400`.

A resposta traz `items` no formato `TransactionResponseDTO` do extrato legado, `nextCursor` (ou `null` na última página) e `summary`. O resumo da primeira página contém `totalIncome`, `totalExpense` e `balance` de todo o conjunto filtrado, inclusive itens de páginas seguintes. Em uma continuação, `summary` é `null`.

O resumo soma receitas sem controle de recebimento por item e transferências de entrada em `totalIncome`. Despesas, faturas positivas, pagamentos de fatura e transferências de saída ou do tipo `TRANSFERENCIA` compõem `totalExpense`. O saldo é a diferença entre os dois totais. Compras em conta de cartão e lançamentos excluídos ficam fora do extrato.

As faturas entram no período pelo vencimento persistido e são exibidas pelo vencimento canônico. A ordenação segue a data efetiva decrescente, transações antes de faturas no empate, criação decrescente e UUID decrescente. Inserções antes do cursor aparecem ao atualizar. Inserções depois do cursor podem aparecer durante a navegação. Alterações podem deslocar itens ou mudar sua participação no conjunto. Após uma mutação, inicie uma nova consulta pela primeira página.

## GET /controle_ja_api/v1/transactions/{id}/counterpart

Recebe o UUID de qualquer lado de uma transferência pareada e retorna o `TransactionResponseDTO` detalhado da contraparte, inclusive fora do período ou da página atual. Retorna `404` se o lançamento ou a contraparte estiver ausente, excluído ou fora do escopo do titular, ou se o lançamento não for parte de uma transferência pareada.

O endpoint legado `GET /controle_ja_api/v1/transactions?start=…&end=…` continua retornando o array do extrato.
