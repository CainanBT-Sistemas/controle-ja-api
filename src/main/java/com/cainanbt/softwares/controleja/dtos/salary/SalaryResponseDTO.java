package com.cainanbt.softwares.controleja.dtos.salary;

import java.math.BigDecimal;
import java.util.List;

/** [taxNotice] e [receipts] so sao preenchidos no Plus. */
public record SalaryResponseDTO(boolean answered, Boolean fixedSalary, BigDecimal grossSalary, int dependents,
                                List<SalaryDeductionDTO> deductions, Integer payDay, Breakdown breakdown,
                                boolean plus,
                                TaxNotice taxNotice, List<Receipt> receipts) {

    public record Breakdown(BigDecimal gross, BigDecimal inss, BigDecimal irrf, BigDecimal otherDeductions,
                            BigDecimal net, int tableYear, boolean outdated) {
    }

    public record TaxNotice(boolean mayNeedToDeclare, BigDecimal annualEstimate, BigDecimal limit, int limitYear) {
    }

    public record Receipt(String month, BigDecimal expected, BigDecimal received) {
    }
}
