package com.example.insurance.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.example.insurance.TestEvents;
import com.example.insurance.messaging.IncomingEvent;

class RentalViewProjectionTest {

    private static RentalView project(IncomingEvent... events) {
        RentalView view = new RentalView("RENT-42AB");
        for (IncomingEvent event : events) {
            RentalViewProjection.apply(view, event);
        }
        return view;
    }

    private static IncomingEvent rental() {
        return TestEvents.parse(TestEvents.rentalConfirmedV1());
    }

    private static IncomingEvent proposed() {
        return TestEvents.parse(TestEvents.proposed());
    }

    private static IncomingEvent accepted() {
        return TestEvents.parse(TestEvents.accepted());
    }

    @Test
    void rentalAloneIsAPartialView() {
        RentalView view = project(rental());

        assertEquals("CONFIRMED", view.getRentalStatus());
        assertEquals("NONE", view.getInsuranceStatus());
        assertEquals("PARTIAL", view.getCompleteness());
        assertNull(view.getOptions(), "V1 does not say anything about options");
    }

    @Test
    void normalOrderEndsAccepted() {
        RentalView view = project(rental(), proposed(), accepted());

        assertEquals("ACCEPTED", view.getInsuranceStatus());
        assertEquals("COMPLETE", view.getCompleteness());
        assertEquals(new BigDecimal("15.0"), view.getTotalPremium());
        assertEquals(3, view.getAppliedEvents());
    }

    @Test
    void adverseOrderConvergesToTheSameState() {
        RentalView normal = project(rental(), proposed(), accepted());
        RentalView adverse = project(accepted(), rental(), proposed());

        assertEquals(normal.getInsuranceStatus(), adverse.getInsuranceStatus());
        assertEquals(normal.getCustomerId(), adverse.getCustomerId());
        assertEquals(normal.getTotalPrice(), adverse.getTotalPrice());
        assertEquals(normal.getLastEventId(), adverse.getLastEventId());
        assertEquals("COMPLETE", adverse.getCompleteness());
    }

    @Test
    void insuranceBeforeRentalIsVisibleButPartial() {
        RentalView view = project(proposed());

        assertEquals("PROPOSED", view.getInsuranceStatus());
        assertNull(view.getRentalStatus());
        assertEquals("PARTIAL", view.getCompleteness());
        assertEquals("ABC123", view.getPlateNumber());
    }

    @Test
    void v2RentalAddsTheOptions() {
        RentalView view = project(TestEvents.parse(TestEvents.rentalConfirmedV2()));

        assertEquals(List.of("GPS"), view.getOptions());
    }
}
