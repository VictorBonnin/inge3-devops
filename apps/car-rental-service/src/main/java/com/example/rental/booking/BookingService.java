package com.example.rental.booking;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.example.rental.entity.Car;
import com.example.rental.events.OutboxEvent;
import com.example.rental.events.RentalEventFactory;
import com.example.rental.pricing.PricingClient;
import com.example.rental.pricing.Quote;
import com.example.rental.service.RentalService;

/**
 * Books a car. The price still requires a synchronous call to pricing-service
 * because the customer needs an immediate answer; the downstream reactions
 * (insurance, read model, analytics) are asynchronous facts.
 */
@Service
public class BookingService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BookingService.class);

    private final RentalService carCatalog;
    private final PricingClient pricingClient;
    private final RentalWriter rentalWriter;
    private final RentalRepository rentalRepository;
    private final RentalQueries rentalQueries;
    private final RentalEventFactory eventFactory;
    private final Clock clock;

    public BookingService(
            RentalService carCatalog,
            PricingClient pricingClient,
            RentalWriter rentalWriter,
            RentalRepository rentalRepository,
            RentalQueries rentalQueries,
            RentalEventFactory eventFactory,
            Clock clock) {
        this.carCatalog = carCatalog;
        this.pricingClient = pricingClient;
        this.rentalWriter = rentalWriter;
        this.rentalRepository = rentalRepository;
        this.rentalQueries = rentalQueries;
        this.eventFactory = eventFactory;
        this.clock = clock;
    }

    public Rental book(CreateRentalRequest request, String correlationId) {
        Car car = carCatalog.getCarByPlate(request.plateNumber())
                .orElseThrow(() -> new CarNotFoundException(request.plateNumber()));
        if (car.isRented()) {
            throw new RentalConflictException("Car " + car.getPlate() + " is already rented");
        }

        // Synchronous dependency: no rental is written when pricing is down (HTTP 503).
        Quote quote = pricingClient.createQuote(car.getCategory(), request.days());

        Instant now = clock.instant();
        LocalDate start = LocalDate.ofInstant(now, ZoneOffset.UTC);
        Rental rental = new Rental(
                request.rentalId() != null ? request.rentalId() : newRentalId(),
                request.customerId(),
                new Rental.Vehicle(car.getPlate(), car.getBrand(), car.getCategory()),
                request.optionsOrEmpty(),
                new Rental.Period(start, start.plusDays(request.days()), request.days()),
                new Rental.Price(money(quote.dailyRate()), money(quote.total()), quote.currency()),
                correlationId,
                now);

        List<OutboxEvent> events = eventFactory.rentalConfirmed(rental, UUID.randomUUID(), now);
        Rental saved = rentalWriter.insertWithOutbox(rental, events);
        carCatalog.rentCar(car.getPlate());
        LOGGER.info("Rental {} confirmed for {} and {} outbox event(s) staged",
                saved.getRentalId(), car.getPlate(), events.size());
        return saved;
    }

    public Rental returnRental(String rentalId) {
        Rental rental = rentalRepository.findByRentalId(rentalId)
                .orElseThrow(() -> new RentalNotFoundException(rentalId));
        if (!rentalQueries.markReturned(rentalId, clock.instant())) {
            throw new RentalConflictException("Rental " + rentalId + " is not active");
        }
        carCatalog.returnCar(rental.getVehicle().plateNumber());
        return rentalRepository.findByRentalId(rentalId).orElseThrow();
    }

    private static String newRentalId() {
        return "RENT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private static BigDecimal money(double amount) {
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP);
    }
}
