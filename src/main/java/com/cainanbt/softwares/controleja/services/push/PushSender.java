package com.cainanbt.softwares.controleja.services.push;

public interface PushSender {
    enum Result { SENT, INVALID_TOKEN, FAILED }

    Result send(String token, PushKind kind);
}
