package com.cainanbt.softwares.controleja.dtos.salary;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * Como o salario cai. Em duas vezes, a primeira parte e o adiantamento e a segunda o restante: informa o
 * percentual do adiantamento (sobre o salario sem descontos) ou os dois valores que caem.
 */
public record SalaryPaymentDTO(
        @Min(value = 1, message = "Informe uma ou duas vezes")
        @Max(value = 2, message = "Informe uma ou duas vezes") int count,
        @Min(value = 1, message = "Informe um dia de 1 a 31")
        @Max(value = 31, message = "Informe um dia de 1 a 31") Integer first,
        @Min(value = 1, message = "Informe um dia de 1 a 31")
        @Max(value = 31, message = "Informe um dia de 1 a 31") Integer second,
        @Min(value = 1, message = "O adiantamento vai de 1% a 99%")
        @Max(value = 99, message = "O adiantamento vai de 1% a 99%") Integer advancePercent,
        @Positive(message = "Informe o valor do adiantamento") @Digits(integer = 9, fraction = 2) BigDecimal firstAmount,
        @Positive(message = "Informe o valor do restante") @Digits(integer = 9, fraction = 2) BigDecimal secondAmount) {
}
