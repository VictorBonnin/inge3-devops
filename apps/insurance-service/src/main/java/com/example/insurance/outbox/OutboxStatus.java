package com.example.insurance.outbox;

/**
 * Relay state machine:
 * PENDING -> PUBLISHING (claimed with a lease) -> PUBLISHED
 * PUBLISHING -> PENDING (failure, retried after a backoff)
 * PUBLISHING -> FAILED (max attempts reached, operator decision required)
 * PUBLISHING with an expired lease is claimable again (crashed relay).
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHING,
    PUBLISHED,
    FAILED
}
