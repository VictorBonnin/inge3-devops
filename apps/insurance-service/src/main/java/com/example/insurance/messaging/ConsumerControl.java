package com.example.insurance.messaging;

/** Pauses a consumer while its read model is rebuilt. */
public interface ConsumerControl {

    void pause(String consumer);

    void resume(String consumer);
}
