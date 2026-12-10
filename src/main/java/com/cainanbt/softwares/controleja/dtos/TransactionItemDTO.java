package com.cainanbt.softwares.controleja.dtos;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record TransactionItemDTO(
        @NotBlank @Size(max = 120) String name,
        @NotNull @DecimalMin("0.01") @Digits(integer = 36, fraction = 2) BigDecimal amount,
        java.util.UUID id
) {
    public TransactionItemDTO(String name, BigDecimal amount) { this(name, amount, null); }
}
