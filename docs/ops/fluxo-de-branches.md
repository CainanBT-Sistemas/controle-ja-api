# Fluxo de branches (GIT-001)

## Caminho
`feature/*` → `feature/1.0.10` (versão em preparo) → `dev` (teste local) → `main` (homologação) → `prod` (produção).

A API e o app têm as branches `dev`, `main` e a de versão; o nome final da branch de produção precisa da sua confirmação.

## Regras
- Cada passagem é por pull request, com a esteira "Esteira de producao" verde.
- Merge só com autorização explícita.
- Nada é enviado direto para `main` ou `prod`.
- Commits dizem o que mudou e por quê.

## Proteção sugerida (API, repositório público)
Na `prod` e na `main`: exigir pull request, exigir o check "Esteira de producao" e bloquear push forçado e exclusão. No app, que é privado, o plano gratuito do GitHub não permite proteção; a regra fica por combinado.

## Situação em 23/12/2026
As branches desta rodada foram criadas em escada, a partir de `feature/cat-005-categorias-padrao`. A última, `feature/seguranca-pre-publicacao`, contém todas: um único pull request por repositório para `feature/1.0.10` leva o conjunto.
