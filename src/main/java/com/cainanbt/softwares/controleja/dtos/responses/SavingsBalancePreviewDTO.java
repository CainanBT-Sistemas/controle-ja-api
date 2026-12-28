package com.cainanbt.softwares.controleja.dtos.responses;

import java.math.BigDecimal;

public record SavingsBalancePreviewDTO(BigDecimal difference, int months, BigDecimal limit, boolean suspicious) {
}
