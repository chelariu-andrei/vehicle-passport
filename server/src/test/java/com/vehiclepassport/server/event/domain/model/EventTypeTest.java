package com.vehiclepassport.server.event.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class EventTypeTest {

    @Test
    void parsesAccident() {
        assertEquals(EventType.ACCIDENT, EventType.parse("accident"));
    }

    @Test
    void accidentRequiresOdometerLikeRepair() {
        assertEquals(EventType.REPAIR.rule(), EventType.ACCIDENT.rule());
    }
}
