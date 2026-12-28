package com.cainanbt.softwares.controleja.dtos.goals;

import java.math.BigDecimal;

public record GoalSettingsResponseDTO(BigDecimal netSalary, boolean alertsEnabled, Suggestions suggestions) {
    public record Suggestions(BigDecimal essentialsMax, BigDecimal saveMonthly, BigDecimal emergencyReserve) {
    }
}
