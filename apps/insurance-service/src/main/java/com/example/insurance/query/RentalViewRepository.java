package com.example.insurance.query;

import java.util.List;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface RentalViewRepository extends MongoRepository<RentalView, String> {

    List<RentalView> findByCustomerIdOrderByLastEventAtDesc(String customerId);
}
