package com.cainanbt.softwares.controleja.services;

import com.cainanbt.softwares.controleja.entities.CreditCard;
import com.cainanbt.softwares.controleja.entities.InstallmentPlan;
import com.cainanbt.softwares.controleja.entities.Transactions;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.repositories.InstallmentPlanRepository;
import com.cainanbt.softwares.controleja.repositories.TransactionRepository;
import com.cainanbt.softwares.controleja.repositories.TripRepository;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class TripExpenseAmountTest {
    private final TransactionRepository transactions = mock(TransactionRepository.class);
    private final InstallmentPlanRepository installments = mock(InstallmentPlanRepository.class);
    private final EntitlementService entitlements = mock(EntitlementService.class, RETURNS_DEEP_STUBS);
    private final TripService service = new TripService(mock(TripRepository.class), transactions, entitlements, installments, null, null, null, null, null);
    private final Users user = Users.builder().id(UUID.randomUUID()).build();

    private Transactions expense(String amount, Transactions parent, CreditCard card) {
        Transactions tx = new Transactions();
        tx.setId(UUID.randomUUID());
        tx.setUser(user);
        tx.setName("Hotel");
        tx.setType(TransactionType.DESPESA);
        tx.setAmount(new BigDecimal(amount));
        tx.setDate(1L);
        tx.setParentTransaction(parent);
        tx.setCreditCard(card);
        return tx;
    }

    private List<BigDecimal> candidates(Transactions... found) {
        when(transactions.findTransactionsByMonth(user.getId(), 0L, 2L)).thenReturn(List.of(found));
        when(entitlements.resolvePlan(user).isPlusEquivalent()).thenReturn(true);
        try (MockedStatic<SecurityContextUtils> security = mockStatic(SecurityContextUtils.class)) {
            security.when(SecurityContextUtils::getCurrentUser).thenReturn(user);
            return service.candidates(0L, 2L).stream().map(e -> e.amount()).toList();
        }
    }

    @Test
    void accountInstallmentPurchaseEntersWholeAndOnlyOnce() {
        Transactions first = expense("100.00", null, null);
        Transactions second = expense("100.00", first, null);
        Transactions third = expense("100.00", first, null);
        when(transactions.findByParentTransactionId(first.getId())).thenReturn(List.of(second, third));

        assertEquals(List.of(new BigDecimal("300.00")), candidates(second, third));
    }

    @Test
    void cardRefundReducesTheExpense() {
        Transactions purchase = expense("300.00", null, new CreditCard());
        InstallmentPlan refund = new InstallmentPlan();
        refund.setAmount(new BigDecimal("-50.00"));
        when(installments.findByPurchaseId(purchase.getId())).thenReturn(List.of(refund));

        assertEquals(List.of(new BigDecimal("250.00")), candidates(purchase));
    }
}
