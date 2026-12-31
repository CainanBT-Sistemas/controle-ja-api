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
        java.util.UUID id,
        // Combinado de reembolso: em quantas parcelas a pessoa vai pagar e quando vence a primeira.
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) @jakarta.validation.constraints.Min(0) @jakarta.validation.constraints.Max(360) Integer receiptInstallments,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) Long receiptFirstDue
) {
    public TransactionItemDTO(String name, BigDecimal amount) { this(name, amount, null); }
    public TransactionItemDTO(String name, BigDecimal amount, java.util.UUID id) { this(name, amount, id, null, null); }
}
