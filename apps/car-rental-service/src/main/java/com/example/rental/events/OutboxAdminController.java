package com.example.rental.events;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Operator view of the outbox (protected by AdminTokenInterceptor on /admin/**). */
@RestController
@RequestMapping("/admin/outbox")
public class OutboxAdminController {

    private final OutboxMetrics metrics;
    private final OutboxStore store;
    private final EventPublisher publisher;
    private final RentalEventFactory eventFactory;
    private final Clock clock;

    public OutboxAdminController(
            OutboxMetrics metrics,
            OutboxStore store,
            EventPublisher publisher,
            RentalEventFactory eventFactory,
            Clock clock) {
        this.metrics = metrics;
        this.store = store;
        this.publisher = publisher;
        this.eventFactory = eventFactory;
        this.clock = clock;
    }

    @GetMapping
    public Map<String, Object> status() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("transport", publisher.transport());
        status.put("publishedVersions", eventFactory.versions());
        status.put("rows", metrics.snapshot());
        return status;
    }

    @PostMapping("/{id}/retry")
    public ResponseEntity<Map<String, String>> retry(@PathVariable String id) {
        if (store.retryFailed(id, clock.instant())) {
            return ResponseEntity.accepted().body(Map.of("id", id, "status", OutboxStatus.PENDING.name()));
        }
        return ResponseEntity.status(409).body(Map.of("error", "Only FAILED rows can be retried"));
    }
}
