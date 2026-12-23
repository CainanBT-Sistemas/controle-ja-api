package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.SalaryReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SalaryReceiptRepository extends JpaRepository<SalaryReceipt, UUID> {

    List<SalaryReceipt> findTop12ByUserIdOrderByMonthDesc(UUID userId);

    Optional<SalaryReceipt> findByUserIdAndMonth(UUID userId, String month);

    @Modifying
    @Query("DELETE FROM SalaryReceipt r WHERE r.userId = :userId")
    void deleteByUserId(UUID userId);
}
