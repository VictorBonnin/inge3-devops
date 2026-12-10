package com.example.insurance.query;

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
 * Denormalized read model "rental + insurance" (CQRS). It duplicates facts
 * owned by car-rental-service and by the insurance aggregate; it is never
 * authoritative and can be rebuilt from projection_events.
 */
@Document(collection = RentalView.COLLECTION)
public class RentalView {

    public static final String COLLECTION = "rental_views";

    @Id
    private String rentalId;

    @Field("customer_id")
    private String customerId;

    @Field("plate_number")
    private String plateNumber;

    @Field("car_brand")
    private String carBrand;

    @Field("car_category")
    private String carCategory;

    private Integer days;

    @Field("start_date")
    private LocalDate startDate;

    @Field("end_date")
    private LocalDate endDate;

    @Field(name = "total_price", targetType = FieldType.DECIMAL128)
    private BigDecimal totalPrice;

    private String currency;

    private List<String> options;

    @Field("rental_status")
    private String rentalStatus;

    @Field("insurance_status")
    private String insuranceStatus = "NONE";

    @Field(name = "daily_premium", targetType = FieldType.DECIMAL128)
    private BigDecimal dailyPremium;

    @Field(name = "total_premium", targetType = FieldType.DECIMAL128)
    private BigDecimal totalPremium;

    @Field("applied_events")
    private int appliedEvents;

    @Field("last_event_id")
    private String lastEventId;

    @Field("last_event_at")
    private Instant lastEventAt;

    @Version
    private Long version;

    protected RentalView() {
    }

    public RentalView(String rentalId) {
        this.rentalId = rentalId;
    }

    void applyRental(
            String customer, String plate, String brand, String category, int rentalDays,
            LocalDate start, LocalDate end, BigDecimal total, String rentalCurrency, List<String> rentalOptions) {
        this.customerId = customer;
        this.plateNumber = plate;
        this.carBrand = brand;
        this.carCategory = category;
        this.days = rentalDays;
        this.startDate = start;
        this.endDate = end;
        this.totalPrice = total;
        this.currency = rentalCurrency;
        if (rentalOptions != null) {
            this.options = List.copyOf(rentalOptions);
        }
        this.rentalStatus = "CONFIRMED";
    }

    /** Insurance status only moves forward: NONE < PROPOSED < ACCEPTED (late events cannot downgrade). */
    void applyInsurance(String status, String plate, BigDecimal daily, BigDecimal total, String premiumCurrency) {
        if (rank(status) < rank(insuranceStatus)) {
            return;
        }
        this.insuranceStatus = status;
        this.dailyPremium = daily;
        this.totalPremium = total;
        if (this.plateNumber == null) {
            this.plateNumber = plate;
        }
        if (this.currency == null) {
            this.currency = premiumCurrency;
        }
    }

    void recordEvent(String eventId, Instant occurredAt) {
        appliedEvents++;
        if (lastEventAt == null || !occurredAt.isBefore(lastEventAt)) {
            lastEventAt = occurredAt;
            lastEventId = eventId;
        }
    }

    private static int rank(String status) {
        return switch (status == null ? "NONE" : status) {
            case "ACCEPTED" -> 2;
            case "PROPOSED" -> 1;
            default -> 0;
        };
    }

    /** PARTIAL until both the rental fact and an insurance fact have been received. */
    public String getCompleteness() {
        return rentalStatus != null && rank(insuranceStatus) > 0 ? "COMPLETE" : "PARTIAL";
    }

    public String getRentalId() {
        return rentalId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getPlateNumber() {
        return plateNumber;
    }

    public String getCarBrand() {
        return carBrand;
    }

    public String getCarCategory() {
        return carCategory;
    }

    public Integer getDays() {
        return days;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public BigDecimal getTotalPrice() {
        return totalPrice;
    }

    public String getCurrency() {
        return currency;
    }

    public List<String> getOptions() {
        return options;
    }

    public String getRentalStatus() {
        return rentalStatus;
    }

    public String getInsuranceStatus() {
        return insuranceStatus;
    }

    public BigDecimal getDailyPremium() {
        return dailyPremium;
    }

    public BigDecimal getTotalPremium() {
        return totalPremium;
    }

    public int getAppliedEvents() {
        return appliedEvents;
    }

    public String getLastEventId() {
        return lastEventId;
    }

    public Instant getLastEventAt() {
        return lastEventAt;
    }
}
