package com.cainanbt.softwares.controleja.dtos.salary;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record SalaryReceiptDTO(
        @NotNull(message = "Informe quanto caiu na conta")
        @Positive(message = "O valor deve ser maior que zero")
        @Digits(integer = 12, fraction = 2, message = "Informe um valor com até duas casas decimais")
        BigDecimal received) {
}
