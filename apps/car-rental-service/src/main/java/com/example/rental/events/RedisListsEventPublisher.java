package com.example.rental.events;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Baseline transport (EDA Labs 02-03, NoSQL Lab 08b). The producer knows the
 * subscriber Lists (destination coupling) and appends to all of them in one
 * Lua script, which removes the router's partial fan-out window.
 */
@Component
@ConditionalOnProperty(name = "events.transport", havingValue = "redis-lists")
public class RedisListsEventPublisher implements EventPublisher {

    static final RedisScript<Long> FAN_OUT = new DefaultRedisScript<>(
            "for _, key in ipairs(KEYS) do redis.call('RPUSH', key, ARGV[1]) end return #KEYS",
            Long.class);

    private final StringRedisTemplate redisTemplate;
    private final Map<String, List<String>> routes;

    public RedisListsEventPublisher(
            StringRedisTemplate redisTemplate,
            @Value("${events.redis.routes:}") String routes) {
        this.redisTemplate = redisTemplate;
        this.routes = parseRoutes(routes);
    }

    @Override
    public void publish(OutboxEvent event) {
        List<String> lists = routes.get(event.getRoutingKey());
        if (lists == null || lists.isEmpty()) {
            throw new PublicationException("No Redis subscriber List for " + event.getRoutingKey());
        }
        Long appended = redisTemplate.execute(FAN_OUT, lists, event.getPayload());
        if (appended == null || appended != lists.size()) {
            throw new PublicationException("Redis did not confirm the fan-out of " + event.getId());
        }
    }

    /** Format: routingKey=list1,list2;otherKey=list3. */
    static Map<String, List<String>> parseRoutes(String value) {
        Map<String, List<String>> parsed = new LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return parsed;
        }
        for (String route : value.split(";")) {
            String[] parts = route.split("=", 2);
            if (parts.length == 2 && !parts[0].isBlank()) {
                parsed.put(parts[0].trim(), Arrays.stream(parts[1].split(","))
                        .map(String::trim).filter(list -> !list.isEmpty()).toList());
            }
        }
        return parsed;
    }

    Map<String, List<String>> routes() {
        return routes;
    }

    @Override
    public String transport() {
        return "redis-lists";
    }
}
