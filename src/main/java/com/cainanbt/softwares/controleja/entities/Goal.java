package com.cainanbt.softwares.controleja.entities;

import com.cainanbt.softwares.controleja.enums.GoalType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "goals", uniqueConstraints = {
        @UniqueConstraint(name = "uk_goals_user_category", columnNames = {"user_id", "category_id"}),
        @UniqueConstraint(name = "uk_goals_account", columnNames = "account_id")
})
@Getter
@Setter
@NoArgsConstructor
public class Goal {
    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private GoalType type;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Category category;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Accounts account;
    @Column(length = 100)
    private String name;
    @Column(name = "target_amount", nullable = false, precision = 38, scale = 2)
    private BigDecimal targetAmount;
    @Column(name = "target_date")
    private LocalDate targetDate;
    @Column(name = "emergency_reserve", nullable = false)
    private boolean emergencyReserve;
    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "created_at", nullable = false)
    private Long createdAt;
    @Column(name = "updated_at")
    private Long updatedAt;
}
