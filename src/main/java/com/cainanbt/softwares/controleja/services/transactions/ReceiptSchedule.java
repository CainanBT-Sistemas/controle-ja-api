package com.cainanbt.softwares.controleja.services.transactions;

import com.cainanbt.softwares.controleja.dtos.TransactionItemDTO;
import com.cainanbt.softwares.controleja.utils.DateUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

/** Próxima parcela combinada de um item a receber. A última absorve os centavos. */
public record ReceiptSchedule(int number, int count, BigDecimal amount, long dueDate) {

    /** Todas as parcelas ainda não cobertas que vencem até a data, inclusive as atrasadas. */
    public static java.util.List<ReceiptSchedule> dueUntil(TransactionItemDTO item, BigDecimal received, long end) {
        java.util.List<ReceiptSchedule> due = new java.util.ArrayList<>();
        BigDecimal covered = received;
        for (ReceiptSchedule part = next(item, covered); part != null && part.dueDate() <= end; part = next(item, covered)) {
            due.add(part);
            covered = covered.add(part.amount());
        }
        return due;
    }

    public static ReceiptSchedule next(TransactionItemDTO item, BigDecimal received) {
        Integer count = item.receiptInstallments();
        if (count == null || count < 1 || item.receiptFirstDue() == null || received.compareTo(item.amount()) >= 0) {
            return null;
        }
        BigDecimal part = item.amount().divide(BigDecimal.valueOf(count), 2, RoundingMode.DOWN);
        int covered = part.signum() == 0 ? 0 : received.divideToIntegralValue(part).intValue();
        int number = Math.min(covered + 1, count);
        BigDecimal dueSoFar = number == count ? item.amount() : part.multiply(BigDecimal.valueOf(number));
        long dueDate = Instant.ofEpochMilli(item.receiptFirstDue()).atZone(DateUtils.zoneId)
                .plusMonths(number - 1L).toInstant().toEpochMilli();
        return new ReceiptSchedule(number, count, dueSoFar.subtract(received), dueDate);
    }
}
