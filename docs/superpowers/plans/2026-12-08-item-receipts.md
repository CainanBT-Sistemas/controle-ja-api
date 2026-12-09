# Recebimentos por item — Controle Já

Plano único DevForge; escopo aprovado em 08/12/2026. App e API na branch `feat/controle-pagamento-itens`.

## Regras financeiras

- Itens têm UUID estável; nome e valor continuam compatíveis com clientes anteriores. Sem controle, soma não excede o valor original da compra. Com controle, limite é o menor entre original e final da compra inteira, evitando itens impossíveis de receber depois de desconto. Restante sem detalhamento é diferente de valor a receber.
- Controle opcional. Despesa320, Ana120 e Bruno120: espera240; após receber ambos, falta receber0 e permanece80 sem detalhar. Pagar a despesa continua uma operação independente.
- Receita com controle inicia pendente. Somente os recebimentos vinculados movimentam saldo e entram nos totais realizados. O lançamento original fica fora desses totais, inclusive quando concluído.
- Projeções de receita usam apenas o valor ainda não recebido; receber tudo não conclui automaticamente.
- Conclusão da despesa exige todos os itens recebidos. Conclusão da receita recebe apenas o restante, com conta e data explícitas; sem restante altera somente o estado. Quando o restante inclui itens pendentes, o ledger persiste a distribuição para permitir estorno exato.
- Estorno debita a conta original uma única vez, mantém histórico e reabre o controle. Em receita, reabre também o estado pendente; em despesa preserva seu pagamento.
- Parcelas bancárias e de cartão compartilham o controle da compra inteira. Ocorrências recorrentes não herdam recebimentos.
- Receita já paga não pode ativar controle sem estorno explícito anterior. Não há cancelamento financeiro automático.

## Contrato API

Base: `/controle_ja_api/v1/transactions/{id}/item-receipts`.

| Método | Caminho | Corpo |
|---|---|---|
| GET | base | — |
| POST | base | `{itemId?,requestId,accountId,amount,date}` |
| DELETE | `/{receiptId}` | — |
| PUT | `/tracking` | `{enabled}` |
| POST | `/complete` | `{requestId,accountId?,date?}` |

`itemId=null` permite receber a parte ainda sem item de uma receita. UUID `requestId` é estável por tentativa; repetir o mesmo pedido não duplica movimento. Reutilização com payload diferente retorna409.

Resumo: `ownerId, enabled, closed, type, amount, detailLimit, detailedAmount, undetailedAmount, expectedAmount, receivedAmount, outstandingAmount, netExpenseAmount, items, receipts`.

Itens: `{id,name,amount,receivedAmount,outstandingAmount,status}`; status `PENDING/PARTIAL/RECEIVED`.

Histórico: `{id,itemId,requestId,accountId,accountName,amount,date,reversedAt,movementId}`. Confirmações sem movimento não aparecem na lista de recebimentos.

Transaction e InvoiceItem: `itemsOwnerId,trackItemReceipts,itemReceiptsClosed,itemReceiptMovement,itemReceiptOwnerId`. Criação aceita `trackItemReceipts` opcional; itens antigos `{name,amount}` seguem aceitos.

## Integridade e concorrência

Ledger PostgreSQL com unicidade `(user_id,request_id)`, FK e migração V13. Snapshots da conta preservam histórico e idempotência após limpeza física de conta/movimento estornado; essas FKs usam `ON DELETE SET NULL`. Exclusão completa do usuário/lançamento preserva a política de remoção completa por cascata. Todas as alterações adquirem o lock financeiro existente do usuário antes da leitura; a transação inclui saldo, movimento, ledger e estado do controle.

Rotas genéricas não editam nem excluem movimentos vinculados. Alterações de itens não removem valores já recebidos nem ocupam a capacidade já recebida sem item. Alterações financeiras em compras com recebimentos ativos exigem estorno. Escopos de recorrência validam cada ocorrência afetada. Reset completo apaga também o ledger em ordem segura, sob o mesmo lock.

## Verificação

- Testes PostgreSQL descartável: despesa/pagamento independente, retry409, estorno idempotente, receita/conclusão sem duplicação, totais realizados, concorrência, propriedade entre usuários, rollback conta inválida, ativação de receita paga, capacidade sem item, parcelas bancárias e cartão, relatório com ajuste de cartão, edição de ocorrência futura com recebimentos e descontos.
- Flyway V1 a V13 também é exercitado por teste em um segundo banco recém-criado, com verificação das FKs e snapshots de retenção.
- Testes unitários afetados recebem mock da dependência nova.
- Ambiente de emulador isolado: API8082, PostgreSQL55432 em container `controleja-itemreceipts-ui`. Flyway aplicou V1 a V13 e Hibernate `validate` concluiu sem erro. E-mail desabilitado e credenciais apenas fictícias de integração.
- Banco do usuário não recebe migrações nesta execução. Sem commits, push ou deploy.

Gate API de 08/12/2026 às18:01:19: **52 testes passaram**, sendo12 integrações em PostgreSQL descartável e40 testes unitários de TransactionServiceImpl; zero falhas/erros/skips. Execução final31s. Evidência: `target/devforge-item-receipts-test.log` e relatórios Surefire. `git diff --check` sem erros.

Os testes de retenção distinguem evidências: uma verificação aplica V1 a V13 em banco novo e confirma as FKs/snapshots; outra remove a associação após estorno, purga fisicamente o movimento e verifica GET, retry e estorno idempotentes. Uma terceira injeta associação ausente num recebimento ativo e garante400 antes de qualquer débito.

A fixture8082 foi reiniciada sem DevTools após recarga automática de classes durante compilação. Os ajustes finais de snapshots foram aplicados somente nessa fixture descartável, preservando o percurso do emulador; ela usa Flyway desabilitado e Hibernatevalidate, enquanto o teste de migração verifica a V13 final em outro banco limpo. Logs: `target/devforge-ui-api-final.log`. Não usar a fixture como banco permanente.

## Gate integrado final — app e API

- API: 52 testes aprovados (12 integrações PostgreSQL e 40 unitários), sem falhas ou testes ignorados. Migração V13 final validada em banco novo. Revisão independente de integridade financeira e segurança concluída sem bloqueios remanescentes após as correções.
- App: suíte completa final com **323 testes aprovados e 1 ignorado**, sem falhas. Evidência: `../controle_ja_mobile/build/devforge-receipts-full-tests-final.log`. Os testes incluem os nove cenários do painel, limite com desconto, manutenção, parcelas, relatórios e preservação do estado recebido ao editar.
- Análise Flutter: zero erros e zero warnings; 103 apontamentos informativos preexistentes. Evidência: `../controle_ja_mobile/build/devforge-receipts-analyze-final.log`. APK debug compilado com sucesso. `git diff --check` sem erros em ambos os repositórios.
- Acessibilidade: testes do diálogo em tela 320×640, fonte 2× e teclado aberto nos modos Claro, Escuro e Sistema; nenhuma exceção de layout. Componentes usam os tokens e controles existentes do app.

### Percurso financeiro no emulador

Somente conta fictícia e PostgreSQL descartável; nenhum movimento ou migração no banco real. A retomada utilizou o emulador independente `DevForgeReceipts` na porta5556, pois o emulador principal5554 já estava com os dados reais do usuário.

1. Banco inicial1000 e despesa paga320 deixam saldo680. Itens Ana120 e Bruno120 totalizam240;80 aparecem como parte própria sem cobrança.
2. Recebimento parcial50 pelo app: saldo730, Ana parcial com70 pendentes, total a receber190 e custo líquido270. Uma interrupção da API foi exibida no diálogo; o retry preservou o pedido e gerou um único registro.
3. Estorno50 pelo app: saldo680, total a receber240 e histórico marcado como estornado. Pagamento da despesa preservado.
4. Receita prevista320, com50 já recebidos: confirmação manual exibiu somente270 restantes. Após confirmar, recebido320, pendente0, controle concluído e saldo1000; duas entradas reais50+270, sem duplicar o lançamento principal.
5. Salvar o editor após a conclusão preservou o estado recebido. A lista exibiu entradas320, saídas320 e balanço0. Abrir uma entrada vinculada levou ao controle de origem sem ações genéricas de salvar/excluir.
6. Estornar270 no controle concluído: saldo730, recebido50, pendente270, `closed=false` e `paid=false`. Histórico preservado e ação de conclusão novamente disponível.

### Aparência e evidências locais

Conferência visual no emulador dos temas Controle Já, Claro e Escuro; Sistema acompanhou a alternância do Android para escuro e claro sem perder os dados do painel. Capturas em `../controle_ja_mobile/build/`: `receipts-brand.png`, `receipts-light.png`, `receipts-dark.png`, `receipts-system-dark.png`, `receipts-system-light.png`, `receipts-dialog.png` e `receipts-complete-dialog.png`. Dumps XML correspondentes documentam as ações e estados.

Limite operacional: o UUID de uma tentativa pendente é preservado ao cancelar/reabrir o diálogo enquanto o painel permanece montado. Não há fila persistente de operações após encerrar o app; ao retornar, o painel consulta o histórico canônico antes de permitir novos recebimentos. Não foram feitos commit, push ou deploy. A migração do banco real permanece para a execução normal da API atualizada.

Mensagens de commit sugeridas:
- API: `feat(transactions): adicionar recebimentos parciais vinculados aos itens`
- App: `feat(transactions): controlar recebimentos por item com estorno e conclusão manual`
