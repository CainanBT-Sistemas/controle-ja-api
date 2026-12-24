package com.cainanbt.softwares.controleja.services.push;

public interface PushSender {
    enum Result { SENT, INVALID_TOKEN, FAILED }

    Result send(String token, PushKind kind);

    /** Com texto proprio; por padrao cai no texto generico. */
    default Result send(String token, PushKind kind, String body) {
        return send(token, kind);
    }
}
