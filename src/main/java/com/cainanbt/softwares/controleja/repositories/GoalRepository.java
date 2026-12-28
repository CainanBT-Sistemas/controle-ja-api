package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.Goal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GoalRepository extends JpaRepository<Goal, UUID> {

    @Query("SELECT g FROM Goal g LEFT JOIN FETCH g.category LEFT JOIN FETCH g.account "
            + "WHERE g.userId = :userId ORDER BY g.sortOrder ASC NULLS LAST, g.createdAt, g.id")
    List<Goal> findAllByUser(@Param("userId") UUID userId);

    Optional<Goal> findByIdAndUserId(UUID id, UUID userId);

    @Modifying
    @Query("DELETE FROM Goal g WHERE g.category.id IN :categoryIds")
    void deleteByCategoryIds(@Param("categoryIds") Collection<UUID> categoryIds);

    @Modifying
    @Query("DELETE FROM Goal g WHERE g.account.id = :accountId")
    void deleteByAccountId(@Param("accountId") UUID accountId);
}
