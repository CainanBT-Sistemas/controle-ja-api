package com.cainanbt.softwares.controleja.dtos.dashboard;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record MonthlyOverviewDTO(String month, BigDecimal income, BigDecimal expense, BigDecimal balance,
                                 Health health, List<CategoryAmount> categories,
                                 List<CategoryAmount> incomeCategories, List<MonthTotal> history) {

    public enum HealthStatus { HEALTHY, ATTENTION, NEGATIVE, NO_DATA }

    public record Health(HealthStatus status, BigDecimal ratio) {
    }

    public record CategoryAmount(UUID id, String name, String color, BigDecimal amount, BigDecimal previousAmount) {
    }

    public record MonthTotal(String month, BigDecimal income, BigDecimal expense) {
    }
}
