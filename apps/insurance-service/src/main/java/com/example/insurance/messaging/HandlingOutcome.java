package com.example.insurance.messaging;

public enum HandlingOutcome {
    /** The business effect was committed by this delivery. */
    APPLIED,
    /** The effect already existed: the delivery is acknowledged without a second effect. */
    DUPLICATE
}
