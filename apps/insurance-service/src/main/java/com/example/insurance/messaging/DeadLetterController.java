package com.example.insurance.messaging;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** /admin/** is protected by AdminTokenInterceptor. */
@RestController
@RequestMapping("/admin/dead-letters")
public class DeadLetterController {

    private static final Set<String> CONSUMERS = Set.of("insurance", "rental-query");

    private final ObjectProvider<DeadLetterAdmin> admin;

    public DeadLetterController(ObjectProvider<DeadLetterAdmin> admin) {
        this.admin = admin;
    }

    @GetMapping("/{consumer}")
    public ResponseEntity<Object> peek(
            @PathVariable String consumer,
            @RequestParam(defaultValue = "20") int limit) {
        DeadLetterAdmin deadLetters = resolve(consumer);
        List<Map<String, Object>> items = deadLetters.peek(consumer, bounded(limit));
        return ResponseEntity.ok(Map.of("consumer", consumer, "transport", deadLetters.transport(),
                "count", items.size(), "items", items));
    }

    @PostMapping("/{consumer}/replay")
    public Map<String, Object> replay(
            @PathVariable String consumer,
            @RequestParam(defaultValue = "1") int limit) {
        DeadLetterAdmin deadLetters = resolve(consumer);
        return Map.of("consumer", consumer, "replayed", deadLetters.replay(consumer, bounded(limit)));
    }

    private DeadLetterAdmin resolve(String consumer) {
        if (!CONSUMERS.contains(consumer)) {
            throw new IllegalArgumentException("Unknown consumer " + consumer + ", expected " + CONSUMERS);
        }
        DeadLetterAdmin deadLetters = admin.getIfAvailable();
        if (deadLetters == null) {
            throw new IllegalStateException("No event transport configured");
        }
        return deadLetters;
    }

    private static int bounded(int limit) {
        return Math.max(1, Math.min(limit, 100));
    }
}
