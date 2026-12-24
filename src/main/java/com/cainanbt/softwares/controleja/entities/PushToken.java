package com.cainanbt.softwares.controleja.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Mapeia o schema; a escrita e feita por SQL no PushRepository. */
@Entity
@Table(name = "push_tokens", indexes = @Index(name = "idx_push_tokens_user", columnList = "userId"))
@Getter
@NoArgsConstructor
public class PushToken {
    @Id
    private UUID id;
    @Column(nullable = false)
    private UUID userId;
    @Column(nullable = false, unique = true, length = 512)
    private String token;
    @Column(nullable = false, length = 16)
    private String platform;
    @Column(nullable = false)
    private Long createdAt;
    @Column(nullable = false)
    private Long lastSeenAt;
}
