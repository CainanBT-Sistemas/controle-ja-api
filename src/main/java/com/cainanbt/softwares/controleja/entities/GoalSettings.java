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

@Entity
@Table(name = "goal_settings")
@Getter
@Setter
@NoArgsConstructor
public class GoalSettings {
    @Id
    @Column(name = "user_id")
    private UUID userId;
    @Column(name = "net_salary", precision = 38, scale = 2)
    private BigDecimal netSalary;
    @Column(name = "alerts_enabled", nullable = false)
    private boolean alertsEnabled;
}
