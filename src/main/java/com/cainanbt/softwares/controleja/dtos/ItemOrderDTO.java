package com.cainanbt.softwares.controleja.dtos;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** Itens na ordem escolhida pelo usuário. */
public record ItemOrderDTO(@NotEmpty @Size(max = 200) List<@NotNull UUID> ids) {
}
