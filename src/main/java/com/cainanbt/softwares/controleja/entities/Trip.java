package com.cainanbt.softwares.controleja.entities;

import com.cainanbt.softwares.controleja.dtos.TripDTO;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;
import java.util.List;
import java.util.UUID;

@Entity @Table(name = "trips")
@Getter @Setter @NoArgsConstructor
public class Trip {
    @Id private UUID id;
    @Column(name = "user_id", nullable = false) private UUID userId;
    @Column(nullable = false, length = 120) private String name;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false) private List<TripDTO.Participant> participants;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false) private List<UUID> expenseIds;
    @JdbcTypeCode(SqlTypes.JSON) private Map<UUID, TripDTO.Adjustment> adjustments;
    @Column(nullable = false) private Long createdAt;
}
