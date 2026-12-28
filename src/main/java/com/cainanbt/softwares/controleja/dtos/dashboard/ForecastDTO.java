package com.cainanbt.softwares.controleja.dtos.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record ForecastDTO(BigDecimal currentBalance, BigDecimal endBalance, BigDecimal lowestBalance,
                          LocalDate lowestDate, BigDecimal dailyEstimate, BigDecimal overdueIncome,
                          Status status, List<Item> items) {

    public enum Status { OK, TIGHT, SHORT }

    public enum Kind { INCOME, EXPENSE, INVOICE, TRANSFER }

    public record Item(LocalDate date, String description, BigDecimal amount, Kind kind) {
    }
}
