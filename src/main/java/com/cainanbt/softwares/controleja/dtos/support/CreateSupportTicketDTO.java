package com.cainanbt.softwares.controleja.dtos.support;

import com.cainanbt.softwares.controleja.enums.SupportTicketType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateSupportTicketDTO(
        @NotNull(message = "O tipo é obrigatório") SupportTicketType type,
        @NotBlank(message = "O título é obrigatório")
        @Size(max = 120, message = "O título deve ter até 120 caracteres") String title,
        @NotBlank(message = "A descrição é obrigatória")
        @Size(max = 4000, message = "A descrição deve ter até 4000 caracteres") String description,
        @Size(max = 120, message = "A tela deve ter até 120 caracteres") String screen,
        @NotBlank(message = "A versão do app é obrigatória") @Size(max = 40) String appVersion,
        @NotBlank(message = "O ambiente é obrigatório") @Size(max = 40) String environment,
        @NotBlank(message = "A plataforma é obrigatória") @Size(max = 40) String platform
) {
}
