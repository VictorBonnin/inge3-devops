package com.example.rental.booking;

import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateRentalRequest(
        @Pattern(regexp = "^RENT-[A-Z0-9-]{4,40}$", message = "must look like RENT-XXXX")
        String rentalId,
        @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9_-]+$")
        String customerId,
        @NotBlank
        String plateNumber,
        @Min(1) @Max(30)
        int days,
        @Size(max = 4)
        List<@Pattern(regexp = "^(GPS|CHILD_SEAT|ADDITIONAL_DRIVER|SNOW_CHAINS)$") String> options) {

    public List<String> optionsOrEmpty() {
        return options == null ? List.of() : options.stream().distinct().toList();
    }
}
