package com.cainanbt.softwares.controleja.dtos.goals;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record GoalSettingsDTO(
        @Positive(message = "O salário deve ser maior que zero")
        @Digits(integer = 12, fraction = 2, message = "Informe um valor com até duas casas decimais")
        BigDecimal netSalary,
        @NotNull(message = "Informe se os avisos estão ligados") Boolean alertsEnabled) {
}
