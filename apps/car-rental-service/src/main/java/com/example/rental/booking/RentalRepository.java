package com.example.rental.booking;

import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Derived queries. Each method corresponds to one access pattern and to one
 * index declared in MongoIndexInitializer.
 */
public interface RentalRepository extends MongoRepository<Rental, String> {

    Optional<Rental> findByRentalId(String rentalId);

    List<Rental> findByCustomerIdOrderByCreatedAtDesc(String customerId);

    List<Rental> findByCustomerIdAndStatusOrderByCreatedAtDesc(String customerId, RentalStatus status);

    List<Rental> findByStatusAndVehicle_Category(RentalStatus status, String category);

    List<Rental> findByStatus(RentalStatus status);
}
