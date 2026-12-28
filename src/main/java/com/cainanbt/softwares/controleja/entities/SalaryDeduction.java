package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Embeddable
@Getter
@AllArgsConstructor
@NoArgsConstructor
public class SalaryDeduction {
    @Column(nullable = false, length = 40)
    private String name;
    @Column(nullable = false, precision = 38, scale = 2)
    private BigDecimal amount;
}
