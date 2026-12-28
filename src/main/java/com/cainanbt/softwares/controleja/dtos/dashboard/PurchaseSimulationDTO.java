package com.cainanbt.softwares.controleja.dtos.dashboard;

import java.math.BigDecimal;
import java.util.List;

public record PurchaseSimulationDTO(Result result, String worstMonth, BigDecimal lowestBalance, BigDecimal endBalance,
                                    Reason reason, String message, List<Month> months,
                                    int comfortableMonths, int tightMonths, int shortMonths) {

    public enum Result { FITS, TIGHT, NOT_FITS, NO_DATA }

    public enum Reason { BALANCE, CARD_LIMIT, NO_INCOME }

    public enum MonthStatus { OK, TIGHT, SHORT, NO_DATA }

    public record Month(String month, BigDecimal installment, BigDecimal endBalance, BigDecimal lowestBalance,
                        MonthStatus status) {
    }
}
