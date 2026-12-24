// Confere se os numeros do app ainda aparecem nas paginas oficiais. Nao altera nada.
import { readFileSync } from 'node:fs';

const data = JSON.parse(readFileSync('src/main/resources/tax/tables.json', 'utf8'));
const table = data.tables.at(-1);
const brl = (value) => value.toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 6 });

async function text(url) {
  const response = await fetch(url, { signal: AbortSignal.timeout(60000) });
  if (!response.ok) throw new Error(`${url} respondeu ${response.status}`);
  return (await response.text()).replace(/<[^>]*>/g, ' ').replace(/&nbsp;/g, ' ');
}

const [inssUrl, irrfUrl, filingUrl] = data.sources;
const reduction = table.reduction;
const expected = [
  [inssUrl, [`JANEIRO DE ${table.year}`, ...table.inss.map((item) => brl(item.upTo))]],
  [irrfUrl, [
    ...table.irrf.filter((item) => item.upTo).map((item) => brl(item.upTo)),
    ...table.irrf.filter((item) => item.deduct).map((item) => brl(item.deduct)),
    ...[table.dependent, table.simplified, reduction.full, reduction.base, reduction.factor,
      reduction.fullUpTo, reduction.partialUpTo].map(brl),
  ]],
  [filingUrl, [brl(data.filing.limit)]],
];

const problems = [];
for (const [url, values] of expected) {
  const page = await text(url);
  for (const value of values) {
    if (!page.includes(value)) problems.push(`"${value}" nao aparece em ${url}`);
  }
}
const year = new Date().getFullYear();
if (year > table.year) problems.push(`Falta a tabela de ${year}: a mais recente e de ${table.year}.`);
if (year > data.filing.year + 1) problems.push(`Conferir a regra de declaracao sobre ${year - 1}.`);

if (problems.length) {
  console.error('Conferir as tabelas em src/main/resources/tax/tables.json:\n- ' + problems.join('\n- '));
  process.exit(1);
}
console.log(`Tabelas de ${table.year} conferem com as paginas oficiais.`);
