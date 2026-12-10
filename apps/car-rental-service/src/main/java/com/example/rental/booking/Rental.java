package com.example.rental.booking;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * Rental aggregate stored as one MongoDB document. The vehicle and price are
 * immutable snapshots taken when the rental is confirmed: later catalogue or
 * tariff changes must not rewrite rental history.
 */
@Document(collection = "rentals")
public class Rental {

    @Id
    private String id;

    /** Business identity, protected by the unique index ux_rentals_rental_id. */
    @Field("rental_id")
    private String rentalId;

    @Field("customer_id")
    private String customerId;

    private Vehicle vehicle;

    private RentalStatus status;

    private List<String> options;

    private Period period;

    private Price price;

    @Field("correlation_id")
    private String correlationId;

    @Field("created_at")
    private Instant createdAt;

    @Field("returned_at")
    private Instant returnedAt;

    @Version
    private Long version;

    protected Rental() {
    }

    public Rental(
            String rentalId,
            String customerId,
            Vehicle vehicle,
            List<String> options,
            Period period,
            Price price,
            String correlationId,
            Instant createdAt) {
        this.rentalId = rentalId;
        this.customerId = customerId;
        this.vehicle = vehicle;
        this.status = RentalStatus.ACTIVE;
        this.options = List.copyOf(options);
        this.period = period;
        this.price = price;
        this.correlationId = correlationId;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getRentalId() {
        return rentalId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public Vehicle getVehicle() {
        return vehicle;
    }

    public RentalStatus getStatus() {
        return status;
    }

    public List<String> getOptions() {
        return options == null ? List.of() : options;
    }

    public Period getPeriod() {
        return period;
    }

    public Price getPrice() {
        return price;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getReturnedAt() {
        return returnedAt;
    }

    public Long getVersion() {
        return version;
    }

    public record Vehicle(
            @Field("plate_number") String plateNumber,
            String brand,
            String category) {
    }

    public record Period(
            @Field("start_date") LocalDate startDate,
            @Field("end_date") LocalDate endDate,
            int days) {
    }

    /** Decimal128 keeps exact monetary values instead of a String or a double. */
    public record Price(
            @Field(name = "daily_rate", targetType = FieldType.DECIMAL128) BigDecimal dailyRate,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal total,
            String currency) {
    }
}
