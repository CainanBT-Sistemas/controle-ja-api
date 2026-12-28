package com.cainanbt.softwares.controleja.dtos.salary;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** [taxNotice] e [receipts] so sao preenchidos no Plus. */
public record SalaryResponseDTO(boolean answered, Boolean fixedSalary, BigDecimal grossSalary, int dependents,
                                List<SalaryDeductionDTO> deductions, SalaryPaymentDTO payment, UUID launchAccountId,
                                Breakdown breakdown, List<Part> parts, List<Occurrence> occurrences,
                                boolean plus,
                                TaxNotice taxNotice, List<Receipt> receipts) {

    public record Breakdown(BigDecimal gross, BigDecimal inss, BigDecimal irrf, BigDecimal otherDeductions,
                            BigDecimal net, int tableYear, boolean outdated) {
    }

    public record TaxNotice(boolean mayNeedToDeclare, BigDecimal annualEstimate, BigDecimal limit, int limitYear) {
    }

    /** Valor de cada parte e a proxima data prevista (nula sem dia informado). */
    public record Part(int part, BigDecimal amount, LocalDate nextDate) {
    }

    /** Pagamentos do mes atual e do seguinte. */
    public record Occurrence(String month, int part, LocalDate date, BigDecimal expected, BigDecimal received,
                             boolean paid) {
    }

    public record Preview(Breakdown breakdown, List<Part> parts) {
    }

    public record Receipt(String month, int part, BigDecimal expected, BigDecimal received) {
    }
}
