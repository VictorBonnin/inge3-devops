package com.example.insurance.query;

import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RentalViewController {

    private final RentalViewRepository views;
    private final ProjectionRebuildService rebuildService;

    public RentalViewController(RentalViewRepository views, ProjectionRebuildService rebuildService) {
        this.views = views;
        this.rebuildService = rebuildService;
    }

    /** 404 = no fact received yet; 200 with completeness=PARTIAL while converging. */
    @GetMapping("/rental-views/{rentalId}")
    public ResponseEntity<RentalView> get(@PathVariable String rentalId) {
        return views.findById(rentalId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/rental-views")
    public List<RentalView> byCustomer(@RequestParam String customerId) {
        return views.findByCustomerIdOrderByLastEventAtDesc(customerId);
    }

    @PostMapping("/admin/rental-views/rebuild")
    public Map<String, Object> rebuild() {
        return rebuildService.rebuild();
    }
}
