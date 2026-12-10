package com.example.rental.booking;

import java.net.URI;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.rental.observability.CorrelationId;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/rentals")
public class RentalController {

    private final BookingService bookingService;
    private final RentalRepository rentalRepository;
    private final RentalQueries rentalQueries;

    public RentalController(
            BookingService bookingService,
            RentalRepository rentalRepository,
            RentalQueries rentalQueries) {
        this.bookingService = bookingService;
        this.rentalRepository = rentalRepository;
        this.rentalQueries = rentalQueries;
    }

    @PostMapping
    public ResponseEntity<RentalResponse> create(@Valid @RequestBody CreateRentalRequest request) {
        Rental rental = bookingService.book(request, CorrelationId.current());
        return ResponseEntity.created(URI.create("/rentals/" + rental.getRentalId()))
                .body(RentalResponse.from(rental));
    }

    @GetMapping("/{rentalId}")
    public ResponseEntity<RentalResponse> get(@PathVariable String rentalId) {
        return rentalRepository.findByRentalId(rentalId)
                .map(RentalResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping
    public List<RentalResponse> search(
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) RentalStatus status,
            @RequestParam(required = false) String category) {
        List<Rental> rentals;
        if (customerId != null && status != null) {
            rentals = rentalRepository.findByCustomerIdAndStatusOrderByCreatedAtDesc(customerId, status);
        } else if (customerId != null) {
            rentals = rentalRepository.findByCustomerIdOrderByCreatedAtDesc(customerId);
        } else if (category != null) {
            rentals = rentalRepository.findByStatusAndVehicle_Category(
                    status != null ? status : RentalStatus.ACTIVE, category);
        } else if (status != null) {
            rentals = rentalRepository.findByStatus(status);
        } else {
            throw new InvalidRequestException("Provide customerId, status or category");
        }
        return rentals.stream().map(RentalResponse::from).toList();
    }

    @PostMapping("/{rentalId}/return")
    public RentalResponse returnRental(@PathVariable String rentalId) {
        return RentalResponse.from(bookingService.returnRental(rentalId));
    }

    @GetMapping("/stats/by-category")
    public List<CategoryStatistics> statisticsByCategory() {
        return rentalQueries.statisticsByCategory();
    }
}
