package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.Transactions;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface GoalSpendingRepository extends org.springframework.data.repository.Repository<Transactions, UUID> {

    record Installment(UUID purchaseId, UUID invoiceId, Long purchaseDate, Integer number, BigDecimal amount,
                       String name, String type, UUID advanceOperationId, UUID categoryId, UUID parentId) {
    }

    /** Parcelas e creditos das compras no cartao feitas ate a data, nas categorias ou subcategorias informadas. */
    @Query("SELECT new com.cainanbt.softwares.controleja.repositories.GoalSpendingRepository$Installment("
            + "i.purchaseId, i.invoices.id, t.date, i.currentInstallment, i.amount, i.name, i.type, "
            + "i.advanceOperationId, c.id, p.id) "
            + "FROM InstallmentPlan i, Transactions t JOIN t.category c LEFT JOIN c.subCategory p "
            + "WHERE i.purchaseId = t.id AND i.user.id = :userId AND i.deletedAt IS NULL "
            + "AND t.type = com.cainanbt.softwares.controleja.enums.TransactionType.DESPESA "
            + "AND t.date <= :end AND (c.id IN :categoryIds OR p.id IN :categoryIds)")
    List<Installment> findCardInstallments(@Param("userId") UUID userId, @Param("categoryIds") Collection<UUID> categoryIds,
                                           @Param("end") Long end);
}
