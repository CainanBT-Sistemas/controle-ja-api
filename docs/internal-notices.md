# Publicação de avisos internos

Uma sessão de operador provisionada com `ROLE_ADMIN` pode publicar via
`POST /controle_ja_api/v1/notices` com autenticação Bearer e JSON.

```json
{"type":"RELEASE","title":"Novidades","body":"Confira as mudanças desta versão."}
```

Inclua `recipientId` com o UUID do destinatário para publicação individual.
Omitir o campo publica para todos, inclusive contas criadas posteriormente.
Os tipos são PROMOTION, RELEASE, SYSTEM, MAINTENANCE, ACCOUNT e LEGAL.
Título e texto são obrigatórios e aceitam até 160 e 10.000 caracteres.
Confirme o escopo antes de enviar. A resposta 201 contém o `id` publicado.

Usuários consultam `GET /notices`, `GET /notices/unread-count` e registram a
leitura com `PUT /notices/{id}/read` sob o mesmo prefixo autenticado.
Cada conta tem seu próprio estado de leitura. A caixa mostra histórico.
