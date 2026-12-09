package com.cainanbt.softwares.controleja.dtos;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.UUID;
public record ItemReceiptDTO(UUID itemId, @NotNull UUID requestId, @NotNull UUID accountId,
    @NotNull @DecimalMin("0.01") @Digits(integer=36,fraction=2) BigDecimal amount, @NotNull Long date) {}
