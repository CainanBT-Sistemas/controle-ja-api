package com.cainanbt.softwares.controleja.dtos.validation;

import jakarta.validation.groups.Default;

/**
 * Grupo de validação aplicado só na criação: inclui as regras padrão e exige campos
 * que na edição são opcionais (ex.: a data do lançamento).
 */
public interface OnCreate extends Default {
}
