package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** Receita prevista ja lancada para um pagamento do mes; impede lancar de novo o que o usuario apagou. */
@Entity
@Table(name = "salary_entries")
@Getter
@Setter
@NoArgsConstructor
public class SalaryEntry {
    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "reference_month", nullable = false, length = 7)
    private String month;
    @Column(nullable = false)
    private int part;
    @Column(name = "transaction_id", nullable = false)
    private UUID transactionId;
}
