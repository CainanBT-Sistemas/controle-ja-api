package com.cainanbt.softwares.controleja.services.push;

import java.util.UUID;

/** Destinatario nulo significa aviso para todos. */
public record NoticePublished(UUID recipientId) {
}
