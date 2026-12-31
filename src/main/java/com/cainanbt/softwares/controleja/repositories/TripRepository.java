package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.Trip;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TripRepository extends JpaRepository<Trip, UUID> {
    List<Trip> findByUserIdOrderByCreatedAtDesc(UUID userId);

    Optional<Trip> findByIdAndUserId(UUID id, UUID userId);
}
