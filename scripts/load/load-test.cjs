// Teste de carga simples (Node 18+). Rodar SOMENTE contra um banco descartavel: ele grava lancamentos.
// LOAD_URL, LOAD_EMAIL, LOAD_PASSWORD (conta ja verificada), LOAD_CONCURRENCY (20), LOAD_REQUESTS (600)
const base = (process.env.LOAD_URL || 'http://127.0.0.1:18080') + '/controle_ja_api/v1';
const concurrency = Number(process.env.LOAD_CONCURRENCY || 20);
const total = Number(process.env.LOAD_REQUESTS || 600);

async function call(path, options = {}) {
  const started = performance.now();
  const response = await fetch(base + path, options);
  const body = await response.text();
  return { status: response.status, ms: performance.now() - started, body };
}

async function main() {
  const login = await call('/auth', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email: process.env.LOAD_EMAIL, password: process.env.LOAD_PASSWORD }),
  });
  if (login.status !== 200) throw new Error(`login falhou: ${login.status} ${login.body}`);
  const headers = { Authorization: `Bearer ${JSON.parse(login.body).tokens.accessToken}`, 'Content-Type': 'application/json' };

  const accounts = JSON.parse((await call('/accounts', { headers })).body);
  const categories = JSON.parse((await call('/categories', { headers })).body);
  const account = accounts[0];
  const category = categories.find((c) => c.categoryType === 'DESPESA') || categories[0];
  const now = Date.now();
  const range = `start=${now - 30 * 864e5}&end=${now + 30 * 864e5}`;
  const scenarios = [
    ['extrato paginado', () => call(`/transactions/page?${range}`, { headers })],
    ['plano', () => call('/users/me/entitlements', { headers })],
    ['contas', () => call('/accounts', { headers })],
    ['criar lancamento', () => call('/transactions', {
      method: 'POST', headers,
      body: JSON.stringify({ name: 'carga', amount: 1, type: 'DESPESA', date: now, accountId: account.id, categoryId: category.id, paid: true, isFixed: false }),
    })],
  ];

  const results = scenarios.map(() => []);
  let next = 0;
  const started = performance.now();
  await Promise.all(Array.from({ length: concurrency }, async () => {
    while (next < total) {
      const i = next++ % scenarios.length;
      results[i].push(await scenarios[i][1]());
    }
  }));
  const seconds = (performance.now() - started) / 1000;

  let failures = 0;
  scenarios.forEach(([name], i) => {
    const times = results[i].map((r) => r.ms).sort((a, b) => a - b);
    const bad = results[i].filter((r) => r.status >= 300);
    failures += bad.length;
    console.log(`${name}: ${times.length} pedidos, p95 ${Math.round(times[Math.floor(times.length * 0.95)])} ms, falhas ${bad.length}`,
      bad.length ? [...new Set(bad.map((r) => r.status))].join(',') : '');
  });

  // Confere se nenhum lancamento aceito se perdeu no saldo.
  const after = JSON.parse((await call('/accounts', { headers })).body).find((a) => a.id === account.id);
  const created = results[3].filter((r) => r.status < 300).length;
  const lost = Math.round(Number(account.currentBalance) - Number(after.currentBalance)) - created;
  console.log(`${total} pedidos em ${seconds.toFixed(1)} s; lancamentos aceitos ${created}; diferenca no saldo ${lost}`);
  process.exitCode = failures || lost ? 1 : 0;
}

main().catch((error) => { console.error(error.message); process.exit(1); });
