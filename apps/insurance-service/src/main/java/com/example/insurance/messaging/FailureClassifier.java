package com.example.insurance.messaging;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.RedisConnectionFailureException;

import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;

/**
 * An unavailable dependency is not the message's fault: the delivery is
 * requeued after a pause without consuming one of its business attempts.
 */
public final class FailureClassifier {

    private FailureClassifier() {
    }

    public static boolean isDependencyOutage(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof DataAccessResourceFailureException
                    || cause instanceof RedisConnectionFailureException
                    || cause instanceof MongoTimeoutException
                    || cause instanceof MongoSocketException) {
                return true;
            }
        }
        return false;
    }
}
