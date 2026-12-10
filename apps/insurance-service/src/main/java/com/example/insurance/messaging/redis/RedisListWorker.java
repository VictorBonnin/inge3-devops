package com.example.insurance.messaging.redis;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisListCommands.Direction;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

import com.example.insurance.messaging.ConsumerMetrics;
import com.example.insurance.messaging.EventHandler;
import com.example.insurance.messaging.EventProcessor;
import com.example.insurance.messaging.FailureClassifier;
import com.example.insurance.messaging.PermanentEventException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Reliable Redis Lists protocol (NoSQL assignment 08b+, EDA Labs 02-03):
 * LMOVE ready -> processing (atomic), process, then LREM processing as the
 * acknowledgement. A failure leaves the event in processing; recovery moves it
 * back to ready (at-least-once). Attempts are counted in a Hash and poison
 * events are moved atomically (Lua) to the dead-letter List.
 */
public class RedisListWorker {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisListWorker.class);

    static final RedisScript<Long> MOVE_TO_DEAD_LETTER = new DefaultRedisScript<>(
            "redis.call('RPUSH', KEYS[2], ARGV[2]); "
                    + "redis.call('HDEL', KEYS[3], ARGV[3]); "
                    + "return redis.call('LREM', KEYS[1], 1, ARGV[1])",
            Long.class);

    static final RedisScript<String> REPLAY_ONE = new DefaultRedisScript<>(
            "local entry = redis.call('LPOP', KEYS[1]); "
                    + "if not entry then return nil end; "
                    + "local envelope = cjson.decode(entry); "
                    + "redis.call('RPUSH', KEYS[2], envelope['payload']); "
                    + "return envelope['payload']",
            String.class);

    private final String consumer;
    private final String ready;
    private final String processing;
    private final String deadLetter;
    private final String attempts;
    private final StringRedisTemplate redis;
    private final EventProcessor processor;
    private final EventHandler handler;
    private final ConsumerMetrics metrics;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final int maxAttempts;

    public RedisListWorker(
            String consumer,
            String keyPrefix,
            StringRedisTemplate redis,
            EventProcessor processor,
            EventHandler handler,
            ConsumerMetrics metrics,
            ObjectMapper objectMapper,
            Clock clock,
            int maxAttempts) {
        this.consumer = consumer;
        this.ready = keyPrefix + ":ready";
        this.processing = keyPrefix + ":processing";
        this.deadLetter = keyPrefix + ":dead-letter";
        this.attempts = keyPrefix + ":attempts";
        this.redis = redis;
        this.processor = processor;
        this.handler = handler;
        this.metrics = metrics;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
    }

    /** @return true when an event was taken from the ready List. */
    public boolean pollOnce() {
        ListOperations<String, String> lists = redis.opsForList();
        String raw = lists.move(ready, Direction.LEFT, processing, Direction.RIGHT);
        if (raw == null) {
            return false;
        }
        try {
            processor.process(raw, handler, "redis-lists");
            acknowledge(raw);
        } catch (PermanentEventException permanent) {
            deadLetter(raw, permanent.reason(), permanent.getMessage(), currentAttempts(raw) + 1);
        } catch (RuntimeException failure) {
            if (FailureClassifier.isDependencyOutage(failure)) {
                metrics.failure(consumer, "requeued", "DEPENDENCY_UNAVAILABLE");
                LOGGER.warn("Dependency unavailable; event stays in {} until recovery", processing);
                return false;
            }
            long attempt = redis.opsForHash().increment(attempts, fingerprint(raw), 1);
            if (attempt >= maxAttempts) {
                deadLetter(raw, "MAX_ATTEMPTS_EXCEEDED", failure.toString(), attempt);
            } else {
                metrics.failure(consumer, "retry", failure.getClass().getSimpleName());
                LOGGER.warn("Attempt {}/{} failed; event stays in {} until recovery: {}",
                        attempt, maxAttempts, processing, failure.toString());
            }
        }
        return true;
    }

    /** LREM is the acknowledgement: it happens only after the business commit. */
    void acknowledge(String raw) {
        Long removed = redis.opsForList().remove(processing, 1, raw);
        if (removed == null || removed != 1) {
            LOGGER.warn("Acknowledgement anomaly on {}: LREM returned {}", processing, removed);
        }
        redis.opsForHash().delete(attempts, fingerprint(raw));
    }

    /** Moves abandoned work back to the head of ready, preserving its order. Single-instance only. */
    public int recover() {
        int recovered = 0;
        while (redis.opsForList().move(processing, Direction.RIGHT, ready, Direction.LEFT) != null) {
            recovered++;
        }
        if (recovered > 0) {
            LOGGER.warn("Recovered {} unacknowledged event(s) from {}", recovered, processing);
        }
        return recovered;
    }

    private void deadLetter(String raw, String reason, String error, long attempt) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("sourceQueue", processing);
        envelope.put("consumer", consumer);
        envelope.put("reason", reason);
        envelope.put("error", error);
        envelope.put("attempts", attempt);
        envelope.put("failedAt", clock.instant().toString());
        envelope.put("payload", raw);
        try {
            Long removed = redis.execute(MOVE_TO_DEAD_LETTER, List.of(processing, deadLetter, attempts),
                    raw, objectMapper.writeValueAsString(envelope), fingerprint(raw));
            metrics.failure(consumer, "dead_letter", reason);
            LOGGER.error("Event moved to {} ({}), LREM={}: {}", deadLetter, reason, removed, error);
        } catch (JsonProcessingException | RuntimeException failure) {
            LOGGER.error("Dead-letter transfer failed, event stays in {}: {}", processing, failure.getMessage());
        }
    }

    private long currentAttempts(String raw) {
        Object value = redis.opsForHash().get(attempts, fingerprint(raw));
        return value == null ? 0 : Long.parseLong(value.toString());
    }

    public List<Map<String, Object>> peekDeadLetters(int limit) {
        List<String> entries = redis.opsForList().range(deadLetter, 0, limit - 1L);
        List<Map<String, Object>> items = new ArrayList<>();
        if (entries == null) {
            return items;
        }
        for (String entry : entries) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> parsed = objectMapper.readValue(entry, Map.class);
                items.add(parsed);
            } catch (JsonProcessingException unreadable) {
                items.add(Map.of("unreadable", entry));
            }
        }
        return items;
    }

    public int replayDeadLetters(int limit) {
        int replayed = 0;
        for (int i = 0; i < limit; i++) {
            if (redis.execute(REPLAY_ONE, List.of(deadLetter, ready)) == null) {
                break;
            }
            replayed++;
        }
        return replayed;
    }

    public String consumer() {
        return consumer;
    }

    static String fingerprint(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
