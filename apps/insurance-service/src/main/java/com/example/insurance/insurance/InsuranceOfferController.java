package com.example.insurance.insurance;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.insurance.observability.CorrelationId;

@RestController
@RequestMapping("/insurance/offers")
public class InsuranceOfferController {

    private final InsuranceOfferService service;
    private final InsuranceOfferRepository repository;

    public InsuranceOfferController(InsuranceOfferService service, InsuranceOfferRepository repository) {
        this.service = service;
        this.repository = repository;
    }

    /** 404 while the RentalConfirmed fact has not been processed yet (eventual consistency). */
    @GetMapping("/{rentalId}")
    public ResponseEntity<InsuranceOfferResponse> get(@PathVariable String rentalId) {
        return service.findByRentalId(rentalId)
                .map(InsuranceOfferResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping
    public List<InsuranceOfferResponse> byStatus(@RequestParam(defaultValue = "PROPOSED") OfferStatus status) {
        return repository.findByStatusOrderByCreatedAtDesc(status).stream()
                .map(InsuranceOfferResponse::from)
                .toList();
    }

    @PostMapping("/{rentalId}/accept")
    public ResponseEntity<InsuranceOfferResponse> accept(@PathVariable String rentalId) {
        return service.accept(rentalId, CorrelationId.current())
                .map(InsuranceOfferResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
