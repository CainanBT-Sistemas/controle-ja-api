package com.cainanbt.softwares.controleja.services.salary;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Estimativa mensal do salario liquido pelas tabelas oficiais. */
public final class SalaryCalculator {

    private SalaryCalculator() {
    }

    /** Contribuicao progressiva: cada aliquota vale so para a parte do salario dentro da faixa. */
    public static BigDecimal inss(BigDecimal gross, TaxTables.Table table) {
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal floor = BigDecimal.ZERO;
        for (TaxTables.Bracket bracket : table.inss()) {
            BigDecimal part = gross.min(bracket.upTo()).subtract(floor).max(BigDecimal.ZERO);
            total = total.add(part.multiply(bracket.rate()));
            floor = bracket.upTo();
        }
        return money(total);
    }

    /** Usa a maior deducao entre a legal (INSS e dependentes) e o desconto simplificado. */
    public static BigDecimal irrf(BigDecimal gross, int dependents, TaxTables.Table table) {
        BigDecimal legal = inss(gross, table).add(table.dependent().multiply(BigDecimal.valueOf(dependents)));
        BigDecimal base = gross.subtract(legal.max(table.simplified())).max(BigDecimal.ZERO);
        TaxTables.Bracket bracket = table.irrf().stream()
                .filter(item -> item.upTo() == null || base.compareTo(item.upTo()) <= 0)
                .findFirst().orElseThrow();
        BigDecimal tax = money(base.multiply(bracket.rate()).subtract(bracket.deduct()).max(BigDecimal.ZERO));
        return money(tax.subtract(reduction(gross, table.reduction())).max(BigDecimal.ZERO));
    }

    private static BigDecimal reduction(BigDecimal gross, TaxTables.Reduction rule) {
        if (gross.compareTo(rule.fullUpTo()) <= 0) {
            return rule.full();
        }
        if (gross.compareTo(rule.partialUpTo()) <= 0) {
            return money(rule.base().subtract(rule.factor().multiply(gross)).max(BigDecimal.ZERO));
        }
        return BigDecimal.ZERO;
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
