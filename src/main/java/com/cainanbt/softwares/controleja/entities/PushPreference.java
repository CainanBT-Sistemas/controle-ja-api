package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

/** Mapeia o schema; a escrita e feita por SQL no PushRepository. */
@Entity
@Table(name = "push_preferences")
@Getter
@NoArgsConstructor
public class PushPreference {
    @Id
    private UUID userId;
    @Column(nullable = false)
    private boolean promotions;
    @Column(nullable = false)
    private boolean supportReplies;
    private LocalDate lastPromotionOn;
}
