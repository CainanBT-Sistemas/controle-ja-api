package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.SalaryProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SalaryProfileRepository extends JpaRepository<SalaryProfile, UUID> {
}
