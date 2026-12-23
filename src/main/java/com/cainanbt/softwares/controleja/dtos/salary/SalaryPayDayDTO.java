package com.cainanbt.softwares.controleja.dtos.salary;

import com.cainanbt.softwares.controleja.enums.PayDayType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Dia fixo (1 a 31) ou n-esimo dia util do mes. */
public record SalaryPayDayDTO(
        @NotNull(message = "Informe o tipo do dia") PayDayType type,
        @Min(value = 1, message = "Informe um dia de 1 a 31")
        @Max(value = 31, message = "Informe um dia de 1 a 31") int day) {
}
