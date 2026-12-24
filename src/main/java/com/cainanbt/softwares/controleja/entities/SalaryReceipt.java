package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/** Quanto era esperado e quanto caiu em um mes. */
@Entity
@Table(name = "salary_receipts")
@Getter
@Setter
@NoArgsConstructor
public class SalaryReceipt {
    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "reference_month", nullable = false, length = 7)
    private String month;
    @Column(nullable = false)
    private int part = 1;
    @Column(name = "expected_amount", nullable = false, precision = 38, scale = 2)
    private BigDecimal expected;
    @Column(name = "received_amount", nullable = false, precision = 38, scale = 2)
    private BigDecimal received;
}
