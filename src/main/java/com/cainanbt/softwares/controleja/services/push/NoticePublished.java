package com.cainanbt.softwares.controleja.services.push;

import java.util.UUID;

/** Destinatario nulo significa aviso para todos. Essencial (conta e legal) ignora preferencia e cota diaria. */
public record NoticePublished(UUID recipientId, boolean essential) {
}
