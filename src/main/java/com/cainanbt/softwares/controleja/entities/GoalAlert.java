package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

/** Mapeia o schema; a escrita e feita por SQL no GoalAlertRepository. */
@Entity
@Table(name = "goal_alerts")
@IdClass(GoalAlert.Key.class)
@Getter
@NoArgsConstructor
public class GoalAlert {
    @Id
    @Column(name = "goal_id")
    private UUID goalId;
    @Id
    @Column(length = 7)
    private String month;
    @Id
    @Column(length = 10)
    private String threshold;

    @EqualsAndHashCode
    public static class Key implements Serializable {
        private UUID goalId;
        private String month;
        private String threshold;
    }
}
