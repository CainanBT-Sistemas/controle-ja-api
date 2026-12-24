package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.PlusTrial;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface PlusTrialRepository extends JpaRepository<PlusTrial, UUID> {

    boolean existsByUserIdAndExpiresAtAfter(UUID userId, Instant instant);
}
