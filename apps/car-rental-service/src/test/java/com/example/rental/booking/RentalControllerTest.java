package com.example.rental.booking;

import static org.hamcrest.Matchers.equalTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(RentalController.class)
class RentalControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BookingService bookingService;

    @MockitoBean
    private RentalRepository rentalRepository;

    @MockitoBean
    private RentalQueries rentalQueries;

    private static Rental rental() {
        LocalDate start = LocalDate.parse("2026-12-10");
        return new Rental("RENT-42AB", "CUST-1", new Rental.Vehicle("ABC123", "Toyota", "economy"),
                List.of("GPS"), new Rental.Period(start, start.plusDays(3), 3),
                new Rental.Price(new BigDecimal("40.00"), new BigDecimal("120.00"), "EUR"),
                "corr-1", Instant.parse("2026-12-10T09:00:00Z"));
    }

    @Test
    void createReturns201WithLocationAndEchoesTheCorrelationId() throws Exception {
        when(bookingService.book(any(), anyString())).thenReturn(rental());

        mockMvc.perform(post("/rentals")
                        .header("X-Correlation-Id", "corr-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"CUST-1\",\"plateNumber\":\"ABC123\",\"days\":3,\"options\":[\"GPS\"]}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/rentals/RENT-42AB"))
                .andExpect(header().string("X-Correlation-Id", "corr-1"))
                .andExpect(jsonPath("$.status", equalTo("ACTIVE")))
                .andExpect(jsonPath("$.price.total", equalTo(120.00)))
                .andExpect(jsonPath("$.period.endDate", equalTo("2026-12-13")));
    }

    @Test
    void invalidRequestIsRejectedWithFieldErrors() throws Exception {
        mockMvc.perform(post("/rentals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"\",\"plateNumber\":\"ABC123\",\"days\":0,\"options\":[\"JETPACK\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.days").exists())
                .andExpect(jsonPath("$.fields.customerId").exists());
    }

    @Test
    void duplicateBusinessIdentifierIsAConflict() throws Exception {
        when(bookingService.book(any(), any())).thenThrow(new DuplicateKeyException("E11000 ux_rentals_rental_id"));

        mockMvc.perform(post("/rentals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rentalId\":\"RENT-42AB\",\"customerId\":\"CUST-1\",\"plateNumber\":\"ABC123\",\"days\":3}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", equalTo("A rental with this business identifier already exists")));
    }

    @Test
    void secondActiveRentalOfTheSameCarIsAConflict() throws Exception {
        when(bookingService.book(any(), any())).thenThrow(new DuplicateKeyException("E11000 ux_rentals_active_plate"));

        mockMvc.perform(post("/rentals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"CUST-1\",\"plateNumber\":\"ABC123\",\"days\":3}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", equalTo("This car already has an active rental")));
    }

    @Test
    void unavailableDatabaseIs503() throws Exception {
        when(bookingService.book(any(), any())).thenThrow(new DataAccessResourceFailureException("timeout"));

        mockMvc.perform(post("/rentals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"CUST-1\",\"plateNumber\":\"ABC123\",\"days\":3}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void unknownCarIs404() throws Exception {
        when(bookingService.book(any(), any())).thenThrow(new CarNotFoundException("NOPE"));

        mockMvc.perform(post("/rentals")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"CUST-1\",\"plateNumber\":\"NOPE\",\"days\":3}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getUnknownRentalIs404AndKnownRentalIs200() throws Exception {
        when(rentalRepository.findByRentalId("RENT-NONE")).thenReturn(Optional.empty());
        when(rentalRepository.findByRentalId("RENT-42AB")).thenReturn(Optional.of(rental()));

        mockMvc.perform(get("/rentals/RENT-NONE")).andExpect(status().isNotFound());
        mockMvc.perform(get("/rentals/RENT-42AB"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicle.plateNumber", equalTo("ABC123")));
    }

    @Test
    void searchByCustomerAndStatusUsesTheDerivedQuery() throws Exception {
        when(rentalRepository.findByCustomerIdAndStatusOrderByCreatedAtDesc("CUST-1", RentalStatus.ACTIVE))
                .thenReturn(List.of(rental()));

        mockMvc.perform(get("/rentals").param("customerId", "CUST-1").param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rentalId", equalTo("RENT-42AB")));
    }

    @Test
    void searchWithoutCriteriaIsABadRequest() throws Exception {
        mockMvc.perform(get("/rentals")).andExpect(status().isBadRequest());
    }
}
