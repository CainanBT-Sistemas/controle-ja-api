package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.SQLDelete;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "vehicles", indexes = {
        @Index(name = "idx_vehicles_user_deleted", columnList = "user_id, deletedAt"),
        @Index(name = "idx_vehicles_user_plate_deleted", columnList = "user_id, plate, deletedAt")
})
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@DynamicUpdate
@Setter
@ToString
@SQLDelete(sql = "UPDATE vehicles SET deleted_at = EXTRACT(EPOCH FROM NOW()) * 1000 WHERE id = ?")
// Sem @SQLRestriction: quem referencia um registro excluído precisa continuar carregando-o.
// Consultas de registros ativos filtram deletedAt explicitamente.
public class Vehicle {
    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String brand;

    @Column(nullable = false)
    private String model;

    @Column(nullable = false)
    private Integer year;

    private String plate;

    @Column(nullable = false)
    private BigDecimal currentOdometer;

    @Column(nullable = false)
    private BigDecimal initialOdometer;

    @Column(nullable = false)
    private Long createdAt;

    @Builder.Default
    @ColumnDefault("false")
    @Column(name = "plan_restricted", nullable = false)
    private Boolean planRestricted = false;

    @Column
    private Double avgKmPerLiterGasoline;

    @Column
    private Double avgKmPerLiterEthanol;

    @Column
    private Double tankCapacity;

    @Column(name = "default_account_id")
    private UUID defaultAccountId;

    @Column(name = "default_card_id")
    private UUID defaultCardId;

    @Column
    private Long updatedAt;

    @Column
    private Long deletedAt;

    @ManyToOne
    @JoinColumn(name = "user_id", nullable = false)
    private Users user;
}
