package com.cainanbt.softwares.controleja.controller;

import com.cainanbt.softwares.controleja.dtos.support.AdminSupportTicketDTO;
import com.cainanbt.softwares.controleja.dtos.support.SupportTicketPageDTO;
import com.cainanbt.softwares.controleja.enums.SupportTicketStatus;
import com.cainanbt.softwares.controleja.services.support.SupportTicketService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Uso do painel do site; restrito a ROLE_ADMIN no SecurityConfig. */
@RestController
@RequiredArgsConstructor
@RequestMapping(SupportAdminController.PATH)
public class SupportAdminController {
    public static final String PATH = "/controle_ja_api/v1/admin/support/tickets";

    private final SupportTicketService service;

    public record Answer(@NotBlank(message = "A resposta é obrigatória")
                         @Size(max = 4000, message = "A resposta deve ter até 4000 caracteres") String response) {
    }

    public record StatusChange(@NotNull(message = "O status é obrigatório") SupportTicketStatus status) {
    }

    @GetMapping
    public SupportTicketPageDTO list(@RequestParam(required = false) SupportTicketStatus status,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size) {
        return service.page(status, page, size);
    }

    @GetMapping("/{id}")
    public AdminSupportTicketDTO find(@PathVariable UUID id) {
        return service.find(id);
    }

    @PutMapping("/{id}/response")
    public AdminSupportTicketDTO answer(@PathVariable UUID id, @Valid @RequestBody Answer request) {
        return service.answer(id, request.response());
    }

    @PutMapping("/{id}/status")
    public AdminSupportTicketDTO changeStatus(@PathVariable UUID id, @Valid @RequestBody StatusChange request) {
        return service.changeStatus(id, request.status());
    }
}
