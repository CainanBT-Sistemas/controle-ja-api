package com.cainanbt.softwares.controleja.services.push;

import java.util.Locale;

public enum PushKind {
    NOTICE, SUPPORT, GOAL;

    /** Valor de data.kind lido pelo app. */
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }
}
