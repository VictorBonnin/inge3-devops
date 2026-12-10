package com.example.insurance.insurance;

import java.util.List;
import java.util.Optional;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface InsuranceOfferRepository extends MongoRepository<InsuranceOffer, String> {

    Optional<InsuranceOffer> findByRentalId(String rentalId);

    boolean existsBySourceEventId(String sourceEventId);

    boolean existsByRentalId(String rentalId);

    List<InsuranceOffer> findByStatusOrderByCreatedAtDesc(OfferStatus status);
}
