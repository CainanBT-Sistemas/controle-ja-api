package com.cainanbt.softwares.controleja.enums;

public enum SupportTicketType {
    PROBLEMA("Problema"),
    SUGESTAO("Sugestão");

    private final String label;

    SupportTicketType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
