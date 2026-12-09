package com.cainanbt.softwares.controleja.repositories;
import com.cainanbt.softwares.controleja.entities.TransactionItemReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface TransactionItemReceiptRepository extends JpaRepository<TransactionItemReceipt,UUID> {
    List<TransactionItemReceipt> findByOwnerIdOrderByCreatedAtAsc(UUID ownerId);
    Optional<TransactionItemReceipt> findByUserIdAndRequestId(UUID userId, UUID requestId);
    boolean existsByOwnerIdAndReversedAtIsNullAndAmountGreaterThan(UUID ownerId, java.math.BigDecimal amount);
}
