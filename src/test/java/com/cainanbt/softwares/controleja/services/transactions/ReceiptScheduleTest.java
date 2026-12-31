package com.cainanbt.softwares.controleja.services.transactions;

import com.cainanbt.softwares.controleja.dtos.TransactionItemDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReceiptScheduleTest {
    private final TransactionItemDTO item = new TransactionItemDTO(
            "Fulano", new BigDecimal("100.00"), UUID.randomUUID(), 3, 1798761600000L);

    @Test
    void chargesOneInstallmentAtATimeAndLastTakesTheCents() {
        assertEquals(new BigDecimal("33.33"), ReceiptSchedule.next(item, BigDecimal.ZERO).amount());
        ReceiptSchedule last = ReceiptSchedule.next(item, new BigDecimal("66.66"));
        assertEquals(3, last.number());
        assertEquals(new BigDecimal("33.34"), last.amount());
    }

    @Test
    void partialPaymentKeepsTheSameInstallmentOpen() {
        ReceiptSchedule next = ReceiptSchedule.next(item, new BigDecimal("10.00"));
        assertEquals(1, next.number());
        assertEquals(new BigDecimal("23.33"), next.amount());
    }

    @Test
    void overdueInstallmentsAreAllListed() {
        assertEquals(3, ReceiptSchedule.dueUntil(item, BigDecimal.ZERO, 4102444800000L).size());
        assertEquals(1, ReceiptSchedule.dueUntil(item, BigDecimal.ZERO, item.receiptFirstDue()).size());
    }

    @Test
    void nothingToChargeWhenPaidOrWithoutPlan() {
        assertNull(ReceiptSchedule.next(item, new BigDecimal("100.00")));
        assertNull(ReceiptSchedule.next(new TransactionItemDTO("x", BigDecimal.TEN), BigDecimal.ZERO));
    }
}
