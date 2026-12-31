-- Quanto de cada gasto entra na divisão, quando não é o valor cheio.
ALTER TABLE trips ADD COLUMN adjustments JSONB;
