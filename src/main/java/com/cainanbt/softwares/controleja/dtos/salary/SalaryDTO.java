package com.cainanbt.softwares.controleja.dtos.salary;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/** Sem salario fixo, os demais campos sao ignorados. */
public record SalaryDTO(
        @NotNull(message = "Informe se você tem salário fixo") Boolean fixedSalary,
        @Positive(message = "O salário deve ser maior que zero")
        @Digits(integer = 9, fraction = 2, message = "Informe um salário com até duas casas decimais")
        BigDecimal grossSalary,
        @Min(value = 0, message = "Dependentes não pode ser negativo")
        @Max(value = 20, message = "Informe até 20 dependentes") Integer dependents,
        @Size(max = 20, message = "Informe até 20 descontos") List<@NotNull @Valid SalaryDeductionDTO> deductions,
        @Min(value = 1, message = "Informe um dia de 1 a 31")
        @Max(value = 31, message = "Informe um dia de 1 a 31") Integer payDay) {
}
