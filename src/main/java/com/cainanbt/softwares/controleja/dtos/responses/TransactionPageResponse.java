package com.cainanbt.softwares.controleja.dtos.responses;

import java.math.BigDecimal;
import java.util.List;

public record TransactionPageResponse(List<TransactionResponseDTO> items, String nextCursor, Summary summary) {
    public record Summary(BigDecimal totalIncome, BigDecimal totalExpense, BigDecimal balance) {}
}
