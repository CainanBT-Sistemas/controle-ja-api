package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.SupportTicket;
import com.cainanbt.softwares.controleja.enums.SupportTicketStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SupportTicketRepository extends JpaRepository<SupportTicket, UUID> {
    /** Serializa a criacao por usuario para o limite anti-spam nao ser furado por pedidos simultaneos. */
    @Query(value = "SELECT id FROM users WHERE id = :userId FOR UPDATE", nativeQuery = true)
    UUID lockUser(@Param("userId") UUID userId);

    long countByUserIdAndCreatedAtGreaterThan(UUID userId, long createdAt);

    List<SupportTicket> findByUserIdOrderByCreatedAtDescNumberDesc(UUID userId);

    Optional<SupportTicket> findByIdAndUserId(UUID id, UUID userId);

    /** Confere e soma no mesmo comando: envios simultaneos nao passam do limite. Retorna 0 sem vaga. */
    @Modifying
    @Query("""
            UPDATE SupportTicket t SET t.attachmentCount = t.attachmentCount + :images
             WHERE t.id = :id AND t.attachmentCount + :images <= :max
            """)
    int reserveAttachments(@Param("id") UUID id, @Param("images") int images, @Param("max") int max);

    @Modifying
    @Query("UPDATE SupportTicket t SET t.attachmentCount = t.attachmentCount - :images WHERE t.id = :id")
    void releaseAttachments(@Param("id") UUID id, @Param("images") int images);

    Page<SupportTicket> findByStatus(SupportTicketStatus status, Pageable pageable);
}
