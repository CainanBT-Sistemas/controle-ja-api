package com.cainanbt.softwares.controleja.dtos;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record SavingsBalanceDTO(
        @NotNull(message = "O novo saldo é obrigatório")
        @Digits(integer = 36, fraction = 2, message = "Informe o saldo com até duas casas decimais")
        BigDecimal newBalance,
        @NotNull(message = "Informe se é rendimento ou ajuste") Kind kind) {

    public enum Kind { YIELD, ADJUSTMENT }
}
