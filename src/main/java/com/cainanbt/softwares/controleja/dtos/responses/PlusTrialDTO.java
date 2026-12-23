package com.cainanbt.softwares.controleja.dtos.responses;

/**
 * Estado do teste do Plus decidido pelo servidor. Datas em ISO-8601 UTC.
 * {@code active}: o Plus atual vem deste teste. {@code availableAt}: quando a ativacao sera liberada.
 */
public record PlusTrialDTO(
        boolean active,
        boolean ended,
        String expiresAt,
        String availableAt,
        boolean canActivate,
        boolean canExtend
) {
}
