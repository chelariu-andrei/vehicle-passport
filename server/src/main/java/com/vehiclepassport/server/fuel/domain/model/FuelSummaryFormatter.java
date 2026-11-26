package com.vehiclepassport.server.fuel.domain.model;

import java.util.List;
import java.util.Map;

/** Demo class for the quality gate walkthrough: formats a fuel entry summary. */
public final class FuelSummaryFormatter {

    private static final List<String> FIELDS = List.of(
            "odometer", "volume", "pricePerUnit", "totalCost", "station", "grade", "fullTank", "notes",
            "consumption", "distance", "tripId", "driver", "route", "tyres", "weather", "payment");

    private FuelSummaryFormatter() {
    }

    /** Builds a plain text summary, one line per known field. */
    public static String format(Map<String, String> values) {
        StringBuilder sb = new StringBuilder();
        for (String field : FIELDS) {
            sb.append(field).append(": ").append(values.getOrDefault(field, "n/a")).append(System.lineSeparator());
        }
        sb.append("fields: ").append(FIELDS.size()).append(System.lineSeparator());
        return sb.toString();
    }
}
