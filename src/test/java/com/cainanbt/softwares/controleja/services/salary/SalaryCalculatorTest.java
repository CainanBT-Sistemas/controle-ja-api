package com.cainanbt.softwares.controleja.services.salary;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SalaryCalculatorTest {

    private final TaxTables.Table table = new TaxTables().forYear(2026);

    private void check(String gross, int dependents, String inss, String irrf) {
        assertEquals(new BigDecimal(inss), SalaryCalculator.inss(new BigDecimal(gross), table));
        assertEquals(new BigDecimal(irrf), SalaryCalculator.irrf(new BigDecimal(gross), dependents, table));
    }

    @Test
    void followsOfficial2026Tables() {
        check("1621.00", 0, "121.58", "0.00");
        check("5000.00", 0, "501.51", "0.00");
        // Acima de 5.000 a redução diminui: 574,29 de imposto menos 179,75 de redução em 6.000.
        check("6000.00", 0, "641.51", "385.10");
        // Acima de 7.350 não há redução, e o INSS para no teto de 8.475,55.
        check("10000.00", 0, "988.09", "1569.55");
        check("20000.00", 0, "988.09", "4319.55");
    }

    @Test
    void dependentsReduceTaxAndFutureYearsUseLatestTable() {
        check("10000.00", 2, "988.09", "1465.27");
        assertEquals(2026, new TaxTables().forYear(2030).year());
    }
}
