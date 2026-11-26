package com.vehiclepassport.server.fuel.domain.model;

import jakarta.ws.rs.core.Response;
import java.util.Map;

/** Demo class for the quality gate walkthrough: formats a fuel entry summary. */
public final class FuelSummaryFormatter {

    private FuelSummaryFormatter() {
    }

    /** Builds a plain text summary; deliberately long to trip the MethodLength rule. */
    public static String format(Map<String, String> values) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        sb.append("odometer: ").append(values.getOrDefault("odometer", "n/a")).append(System.lineSeparator());
        if (values.containsKey("odometer") && values.get("odometer").isBlank()) {
            sb.append("  (empty odometer)").append(System.lineSeparator());
        }
        count++;
        sb.append("volume: ").append(values.getOrDefault("volume", "n/a")).append(System.lineSeparator());
        if (values.containsKey("volume") && values.get("volume").isBlank()) {
            sb.append("  (empty volume)").append(System.lineSeparator());
        }
        count++;
        sb.append("pricePerUnit: ").append(values.getOrDefault("pricePerUnit", "n/a")).append(System.lineSeparator());
        if (values.containsKey("pricePerUnit") && values.get("pricePerUnit").isBlank()) {
            sb.append("  (empty pricePerUnit)").append(System.lineSeparator());
        }
        count++;
        sb.append("totalCost: ").append(values.getOrDefault("totalCost", "n/a")).append(System.lineSeparator());
        if (values.containsKey("totalCost") && values.get("totalCost").isBlank()) {
            sb.append("  (empty totalCost)").append(System.lineSeparator());
        }
        count++;
        sb.append("station: ").append(values.getOrDefault("station", "n/a")).append(System.lineSeparator());
        if (values.containsKey("station") && values.get("station").isBlank()) {
            sb.append("  (empty station)").append(System.lineSeparator());
        }
        count++;
        sb.append("grade: ").append(values.getOrDefault("grade", "n/a")).append(System.lineSeparator());
        if (values.containsKey("grade") && values.get("grade").isBlank()) {
            sb.append("  (empty grade)").append(System.lineSeparator());
        }
        count++;
        sb.append("fullTank: ").append(values.getOrDefault("fullTank", "n/a")).append(System.lineSeparator());
        if (values.containsKey("fullTank") && values.get("fullTank").isBlank()) {
            sb.append("  (empty fullTank)").append(System.lineSeparator());
        }
        count++;
        sb.append("notes: ").append(values.getOrDefault("notes", "n/a")).append(System.lineSeparator());
        if (values.containsKey("notes") && values.get("notes").isBlank()) {
            sb.append("  (empty notes)").append(System.lineSeparator());
        }
        count++;
        sb.append("consumption: ").append(values.getOrDefault("consumption", "n/a")).append(System.lineSeparator());
        if (values.containsKey("consumption") && values.get("consumption").isBlank()) {
            sb.append("  (empty consumption)").append(System.lineSeparator());
        }
        count++;
        sb.append("distance: ").append(values.getOrDefault("distance", "n/a")).append(System.lineSeparator());
        if (values.containsKey("distance") && values.get("distance").isBlank()) {
            sb.append("  (empty distance)").append(System.lineSeparator());
        }
        count++;
        sb.append("tripId: ").append(values.getOrDefault("tripId", "n/a")).append(System.lineSeparator());
        if (values.containsKey("tripId") && values.get("tripId").isBlank()) {
            sb.append("  (empty tripId)").append(System.lineSeparator());
        }
        count++;
        sb.append("driver: ").append(values.getOrDefault("driver", "n/a")).append(System.lineSeparator());
        if (values.containsKey("driver") && values.get("driver").isBlank()) {
            sb.append("  (empty driver)").append(System.lineSeparator());
        }
        count++;
        sb.append("route: ").append(values.getOrDefault("route", "n/a")).append(System.lineSeparator());
        if (values.containsKey("route") && values.get("route").isBlank()) {
            sb.append("  (empty route)").append(System.lineSeparator());
        }
        count++;
        sb.append("tyres: ").append(values.getOrDefault("tyres", "n/a")).append(System.lineSeparator());
        if (values.containsKey("tyres") && values.get("tyres").isBlank()) {
            sb.append("  (empty tyres)").append(System.lineSeparator());
        }
        count++;
        sb.append("weather: ").append(values.getOrDefault("weather", "n/a")).append(System.lineSeparator());
        if (values.containsKey("weather") && values.get("weather").isBlank()) {
            sb.append("  (empty weather)").append(System.lineSeparator());
        }
        count++;
        sb.append("payment: ").append(values.getOrDefault("payment", "n/a")).append(System.lineSeparator());
        if (values.containsKey("payment") && values.get("payment").isBlank()) {
            sb.append("  (empty payment)").append(System.lineSeparator());
        }
        count++;
        sb.append("fields: ").append(count).append(System.lineSeparator());
        return sb.toString();
    }

    /** Domain code must not know about HTTP: this trips the architecture rule. */
    public static Response asResponse(Map<String, String> values) {
        return Response.ok(format(values)).build();
    }
}
