package com.example.insurance.messaging.redis;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.insurance.insurance.RentalConfirmedHandler;
import com.example.insurance.messaging.ConsumerControl;
import com.example.insurance.messaging.ConsumerMetrics;
import com.example.insurance.messaging.DeadLetterAdmin;
import com.example.insurance.messaging.EventProcessor;
import com.example.insurance.query.RentalViewProjector;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Polls one ready List per logical consumer. Polling and recovery run on the
 * single scheduler thread, so recovery never steals work from this instance;
 * it is still unsafe with several instances (see the visibility-timeout design
 * in rendus/lab03).
 */
@Component
@ConditionalOnProperty(name = "events.transport", havingValue = "redis-lists")
public class RedisListConsumers implements ConsumerControl, DeadLetterAdmin {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisListConsumers.class);
    private static final int MAX_EVENTS_PER_TICK = 20;

    private final Map<String, RedisListWorker> workers;
    private final Set<String> paused = ConcurrentHashMap.newKeySet();
    private final boolean enabled;

    public RedisListConsumers(
            StringRedisTemplate redis,
            EventProcessor processor,
            RentalConfirmedHandler insuranceHandler,
            RentalViewProjector projector,
            ConsumerMetrics metrics,
            ObjectMapper objectMapper,
            Clock clock,
            @Value("${events.redis.consumers.insurance}") String insuranceKeys,
            @Value("${events.redis.consumers.rental-query}") String rentalQueryKeys,
            @Value("${events.consumer.max-attempts:4}") int maxAttempts,
            @Value("${events.consumer.enabled:true}") boolean enabled) {
        this.workers = Map.of(
                "insurance", new RedisListWorker("insurance", insuranceKeys, redis, processor, insuranceHandler,
                        metrics, objectMapper, clock, maxAttempts),
                "rental-query", new RedisListWorker("rental-query", rentalQueryKeys, redis, processor, projector,
                        metrics, objectMapper, clock, maxAttempts));
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        if (enabled) {
            recoverAll();
        }
    }

    @Scheduled(fixedDelayString = "${events.redis.poll-delay-ms:500}", initialDelay = 2000)
    public void poll() {
        if (!enabled) {
            return;
        }
        for (RedisListWorker worker : workers.values()) {
            if (paused.contains(worker.consumer())) {
                continue;
            }
            try {
                int handled = 0;
                while (handled < MAX_EVENTS_PER_TICK && worker.pollOnce()) {
                    handled++;
                }
            } catch (RuntimeException redisUnavailable) {
                LOGGER.warn("Redis consumer {} paused: {}", worker.consumer(), redisUnavailable.getMessage());
            }
        }
    }

    @Scheduled(fixedDelayString = "${events.redis.recovery-delay-ms:30000}",
            initialDelayString = "${events.redis.recovery-delay-ms:30000}")
    public void recoverAll() {
        for (RedisListWorker worker : workers.values()) {
            try {
                worker.recover();
            } catch (RuntimeException redisUnavailable) {
                LOGGER.warn("Recovery of {} skipped: {}", worker.consumer(), redisUnavailable.getMessage());
            }
        }
    }

    @Override
    public void pause(String consumer) {
        paused.add(consumer);
    }

    @Override
    public void resume(String consumer) {
        paused.remove(consumer);
    }

    @Override
    public List<Map<String, Object>> peek(String consumer, int limit) {
        return worker(consumer).peekDeadLetters(limit);
    }

    @Override
    public int replay(String consumer, int limit) {
        return worker(consumer).replayDeadLetters(limit);
    }

    @Override
    public String transport() {
        return "redis-lists";
    }

    private RedisListWorker worker(String consumer) {
        RedisListWorker worker = workers.get(consumer);
        if (worker == null) {
            throw new IllegalArgumentException("Unknown consumer " + consumer);
        }
        return worker;
    }
}
