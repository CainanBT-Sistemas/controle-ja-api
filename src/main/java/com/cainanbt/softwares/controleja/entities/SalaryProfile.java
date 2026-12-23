package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Resposta do usuario sobre o salario; a existencia da linha indica que ja respondeu. */
@Entity
@Table(name = "salary_profiles")
@Getter
@Setter
@NoArgsConstructor
public class SalaryProfile {
    @Id
    @Column(name = "user_id")
    private UUID userId;
    @Column(name = "fixed_salary", nullable = false)
    private boolean fixedSalary;
    @Column(name = "gross_salary", precision = 38, scale = 2)
    private BigDecimal grossSalary;
    @Column(nullable = false)
    private int dependents;
    @Column(name = "pay_day")
    private Integer payDay;
    @Column(name = "updated_at", nullable = false)
    private Long updatedAt;
    @ElementCollection
    @CollectionTable(name = "salary_deductions", joinColumns = @JoinColumn(name = "user_id"))
    @OrderColumn(name = "position")
    private List<SalaryDeduction> deductions = new ArrayList<>();
}
