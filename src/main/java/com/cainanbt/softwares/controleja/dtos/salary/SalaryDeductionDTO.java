package com.cainanbt.softwares.controleja.dtos.salary;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record SalaryDeductionDTO(
        @NotBlank(message = "Informe o nome do desconto")
        @Size(max = 40, message = "O nome do desconto pode ter até 40 caracteres") String name,
        @NotNull(message = "Informe o valor do desconto")
        @Positive(message = "O valor do desconto deve ser maior que zero")
        @Digits(integer = 12, fraction = 2, message = "Informe um valor com até duas casas decimais")
        BigDecimal amount) {
}
