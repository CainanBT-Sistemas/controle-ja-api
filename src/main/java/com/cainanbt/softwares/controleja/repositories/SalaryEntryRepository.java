package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.SalaryEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SalaryEntryRepository extends JpaRepository<SalaryEntry, UUID> {

    List<SalaryEntry> findByUserId(UUID userId);
}
