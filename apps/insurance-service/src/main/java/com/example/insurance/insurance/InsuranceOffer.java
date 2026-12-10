package com.example.insurance.insurance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * Insurance aggregate: the source of truth for the offer and its acceptance
 * (NoSQL Lab 12). One document holds the whole invariant "one offer per
 * rental, PROPOSED -> ACCEPTED once". The vehicle is a snapshot copied from
 * the RentalConfirmed fact, not a reference to the rental database.
 */
@Document(collection = "insurance_offers")
public class InsuranceOffer {

    @Id
    private String id;

    @Field("rental_id")
    private String rentalId;

    /** eventId of RentalConfirmed: the idempotence key (unique index). */
    @Field("source_event_id")
    private String sourceEventId;

    @Field("source_event_version")
    private int sourceEventVersion;

    @Field("customer_id")
    private String customerId;

    private Vehicle vehicle;

    private int days;

    private List<String> options;

    @Field(name = "rental_daily_rate", targetType = FieldType.DECIMAL128)
    private BigDecimal rentalDailyRate;

    @Field(name = "daily_premium", targetType = FieldType.DECIMAL128)
    private BigDecimal dailyPremium;

    @Field(name = "total_premium", targetType = FieldType.DECIMAL128)
    private BigDecimal totalPremium;

    private String currency;

    private OfferStatus status;

    @Field("proposed_event_id")
    private String proposedEventId;

    @Field("accepted_event_id")
    private String acceptedEventId;

    @Field("correlation_id")
    private String correlationId;

    @Field("created_at")
    private Instant createdAt;

    @Field("updated_at")
    private Instant updatedAt;

    @Field("accepted_at")
    private Instant acceptedAt;

    @Version
    private Long version;

    protected InsuranceOffer() {
    }

    public static InsuranceOffer propose(
            RentalFacts facts, PremiumCalculator.Premium premium, String proposedEventId, Instant now) {
        InsuranceOffer offer = new InsuranceOffer();
        offer.rentalId = facts.rentalId();
        offer.sourceEventId = facts.eventId();
        offer.sourceEventVersion = facts.eventVersion();
        offer.customerId = facts.customerId();
        offer.vehicle = new Vehicle(facts.plateNumber(), facts.brand(), facts.category());
        offer.days = facts.days();
        offer.options = facts.options();
        offer.rentalDailyRate = facts.dailyRate();
        offer.dailyPremium = premium.daily();
        offer.totalPremium = premium.total();
        offer.currency = facts.currency();
        offer.status = OfferStatus.PROPOSED;
        offer.proposedEventId = proposedEventId;
        offer.correlationId = facts.correlationId();
        offer.createdAt = now;
        offer.updatedAt = now;
        return offer;
    }

    public String getId() {
        return id;
    }

    public String getRentalId() {
        return rentalId;
    }

    public String getSourceEventId() {
        return sourceEventId;
    }

    public int getSourceEventVersion() {
        return sourceEventVersion;
    }

    public String getCustomerId() {
        return customerId;
    }

    public Vehicle getVehicle() {
        return vehicle;
    }

    public int getDays() {
        return days;
    }

    public List<String> getOptions() {
        return options == null ? List.of() : options;
    }

    public BigDecimal getRentalDailyRate() {
        return rentalDailyRate;
    }

    public BigDecimal getDailyPremium() {
        return dailyPremium;
    }

    public BigDecimal getTotalPremium() {
        return totalPremium;
    }

    public String getCurrency() {
        return currency;
    }

    public OfferStatus getStatus() {
        return status;
    }

    public String getProposedEventId() {
        return proposedEventId;
    }

    public String getAcceptedEventId() {
        return acceptedEventId;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public Long getVersion() {
        return version;
    }

    public record Vehicle(
            @Field("plate_number") String plateNumber,
            String brand,
            String category) {
    }
}
