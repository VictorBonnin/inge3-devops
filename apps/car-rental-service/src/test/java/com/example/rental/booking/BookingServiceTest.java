package com.example.rental.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.example.rental.events.OutboxEvent;
import com.example.rental.events.RentalEventFactory;
import com.example.rental.pricing.PricingClient;
import com.example.rental.pricing.PricingServiceUnavailableException;
import com.example.rental.pricing.Quote;
import com.example.rental.service.RentalService;
import com.fasterxml.jackson.databind.ObjectMapper;

class BookingServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T09:00:00Z"), ZoneOffset.UTC);
    private RentalService catalog;
    private PricingClient pricingClient;
    private RentalWriter writer;
    private BookingService service;

    @BeforeEach
    void setUp() {
        catalog = new RentalService();
        pricingClient = mock(PricingClient.class);
        writer = mock(RentalWriter.class);
        when(writer.insertWithOutbox(any(), anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        service = new BookingService(catalog, pricingClient, writer, mock(RentalRepository.class),
                mock(RentalQueries.class), new RentalEventFactory(new ObjectMapper(), "1,2"), clock);
    }

    @Test
    @SuppressWarnings("unchecked")
    void bookingWritesTheRentalAndOneOutboxRowPerVersionInOneCall() {
        when(pricingClient.createQuote("economy", 3)).thenReturn(new Quote("economy", 3, 40.0, 120.0, "EUR"));

        Rental rental = service.book(new CreateRentalRequest(null, "CUST-1", "ABC123", 3, List.of("GPS")), "corr-1");

        ArgumentCaptor<List<OutboxEvent>> events = ArgumentCaptor.forClass(List.class);
        verify(writer).insertWithOutbox(any(Rental.class), events.capture());
        assertEquals(2, events.getValue().size());
        assertTrue(rental.getRentalId().startsWith("RENT-"));
        assertEquals(RentalStatus.ACTIVE, rental.getStatus());
        assertEquals(new BigDecimal("120.00"), rental.getPrice().total());
        assertEquals(LocalDate.parse("2026-12-13"), rental.getPeriod().endDate());
        assertEquals("corr-1", rental.getCorrelationId());
        assertTrue(catalog.getCarByPlate("ABC123").orElseThrow().isRented());
    }

    @Test
    void clientSuppliedRentalIdIsKept() {
        when(pricingClient.createQuote("premium", 1)).thenReturn(new Quote("premium", 1, 100.0, 100.0, "EUR"));

        Rental rental = service.book(new CreateRentalRequest("RENT-CLIENT-1", "CUST-1", "DEF456", 1, null), null);

        assertEquals("RENT-CLIENT-1", rental.getRentalId());
        assertEquals(List.of(), rental.getOptions());
    }

    @Test
    void unknownCarIsRejectedBeforeCallingPricing() {
        assertThrows(CarNotFoundException.class,
                () -> service.book(new CreateRentalRequest(null, "CUST-1", "NOPE", 3, null), null));
        verify(pricingClient, never()).createQuote(any(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void rentedCarIsAConflict() {
        catalog.rentCar("ABC123");

        assertThrows(RentalConflictException.class,
                () -> service.book(new CreateRentalRequest(null, "CUST-1", "ABC123", 3, null), null));
    }

    @Test
    void pricingOutageWritesNothing() {
        when(pricingClient.createQuote("economy", 3))
                .thenThrow(new PricingServiceUnavailableException("down", null));

        assertThrows(PricingServiceUnavailableException.class,
                () -> service.book(new CreateRentalRequest(null, "CUST-1", "ABC123", 3, null), null));
        verify(writer, never()).insertWithOutbox(any(), anyList());
        assertTrue(!catalog.getCarByPlate("ABC123").orElseThrow().isRented());
    }
}
