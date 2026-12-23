package com.cainanbt.softwares.controleja.dtos.goals;

import com.cainanbt.softwares.controleja.enums.GoalStatus;
import com.cainanbt.softwares.controleja.enums.GoalType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record GoalResponseDTO(UUID id, GoalType type, String name, UUID categoryId, String categoryName,
                              UUID accountId, String accountName, BigDecimal targetAmount, BigDecimal currentAmount,
                              BigDecimal percent, GoalStatus status, LocalDate targetDate, BigDecimal monthlyNeeded,
                              boolean emergencyReserve, Integer sortOrder) {
}
