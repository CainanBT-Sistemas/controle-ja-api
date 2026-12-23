package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.GoalSettings;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface GoalSettingsRepository extends JpaRepository<GoalSettings, UUID> {
}
