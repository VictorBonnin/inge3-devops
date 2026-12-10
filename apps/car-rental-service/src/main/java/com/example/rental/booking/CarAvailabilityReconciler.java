package com.example.rental.booking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.example.rental.service.RentalService;

/**
 * The car catalogue is still in memory (checkpoint 03). MongoDB is the source
 * of truth for bookings, so availability is rebuilt from ACTIVE rentals after
 * a restart.
 */
@Component
@ConditionalOnProperty(name = "app.reconcile-on-startup", havingValue = "true", matchIfMissing = true)
public class CarAvailabilityReconciler {

    private static final Logger LOGGER = LoggerFactory.getLogger(CarAvailabilityReconciler.class);

    private final RentalRepository rentalRepository;
    private final RentalService carCatalog;

    public CarAvailabilityReconciler(RentalRepository rentalRepository, RentalService carCatalog) {
        this.rentalRepository = rentalRepository;
        this.carCatalog = carCatalog;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void reconcile() {
        try {
            int count = 0;
            for (Rental rental : rentalRepository.findByStatus(RentalStatus.ACTIVE)) {
                if (carCatalog.rentCar(rental.getVehicle().plateNumber())) {
                    count++;
                }
            }
            LOGGER.info("Car availability reconciled from MongoDB: {} car(s) rented", count);
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Could not reconcile car availability from MongoDB: {}", unavailable.getMessage());
        }
    }
}
