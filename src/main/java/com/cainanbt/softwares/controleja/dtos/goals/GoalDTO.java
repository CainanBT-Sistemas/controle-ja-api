package com.cainanbt.softwares.controleja.dtos.goals;

import com.cainanbt.softwares.controleja.enums.GoalType;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record GoalDTO(
        @NotNull(message = "Informe o tipo da meta") GoalType type,
        @Size(max = 100, message = "O nome pode ter até 100 caracteres") String name,
        UUID categoryId,
        UUID accountId,
        @NotNull(message = "Informe o valor da meta")
        @Positive(message = "O valor da meta deve ser maior que zero")
        @Digits(integer = 12, fraction = 2, message = "Informe um valor com até duas casas decimais")
        BigDecimal targetAmount,
        LocalDate targetDate,
        Boolean emergencyReserve) {
}
