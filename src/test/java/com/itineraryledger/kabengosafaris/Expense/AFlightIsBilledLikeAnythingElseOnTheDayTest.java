package com.itineraryledger.kabengosafaris.Expense;

import com.itineraryledger.kabengosafaris.Expense.Enums.ExpenseSubjectType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Anything a safari day can be charged for, it can be billed for.
 *
 * <p>A flight was priced from the day it was possible to add one: it reaches the cost estimate as
 * its own line, with its own {@code flightsSto} total, and the client pays for it. The carrier's
 * invoice had nowhere to go. {@code ExpenseSubjectType} knew about four things and a sector was
 * not one of them, so the money went out through a bill that pointed at the trip and at nothing
 * on it - the flight row could never say it was covered, nothing stopped it being paid twice, and
 * the cost landed on the trip rather than on the day it belongs to.
 *
 * <p>That is a worse failure than not supporting flights at all, because the half that worked made
 * it look handled. This test exists so the next billable row on a day is noticed before it ships
 * rather than months later.
 */
class AFlightIsBilledLikeAnythingElseOnTheDayTest {

    private static final Path ROOT = Path.of("src/main/java/com/itineraryledger/kabengosafaris");

    @Test
    @DisplayName("a seat is a thing a bill can pay for")
    void flightIsASubjectType() {
        assertDoesNotThrow(() -> ExpenseSubjectType.valueOf("FLIGHT"),
            "a flight on a safari day can be sold to the client but not billed by the supplier");
        assertEquals("Flight", ExpenseSubjectType.FLIGHT.getDisplayName());
    }

    @Test
    @DisplayName("every kind of row the cost estimate charges for can also be billed")
    void nothingIsChargedForAndNotBillable() throws IOException {
        /*
         * The cost estimate's own vocabulary, which is what the client is charged under. Each of
         * these has to have somewhere for a supplier invoice to attach, or it is money out with no
         * trail back to the day that caused it.
         */
        List<String> chargedFor = List.of("ACCOMMODATION", "PARK", "PARK_ACTIVITY", "DAY_ACTIVITY", "FLIGHT");

        List<String> billable = new ArrayList<>();
        for (ExpenseSubjectType type : ExpenseSubjectType.values()) billable.add(type.name());

        List<String> missing = new ArrayList<>(chargedFor);
        missing.removeAll(billable);
        assertTrue(missing.isEmpty(),
            "the cost estimate charges for " + missing + " and no bill can be attached to it, so "
                + "the supplier's invoice has to point at the trip and at nothing on it");
    }

    @Test
    @DisplayName("the carrier carries the account we settle, like a lodge does")
    void anAirlineKnowsItsVendor() throws IOException {
        /*
         * Without this the bill drawer has no default and somebody picks the vendor by hand every
         * time - which is how the same airline ends up as two vendors and the spend on it reads as
         * half of what it is. A lodge has had this link for as long as stays have been billable.
         */
        String airline = Files.readString(ROOT.resolve("Flight/Entity/Airline.java"));
        assertTrue(airline.contains("private com.itineraryledger.kabengosafaris.Vendor.Entity.Vendor vendor;"),
            "Airline has no vendor link, so a flight bill cannot know who to pay");
        assertTrue(airline.contains("@JoinColumn(name = \"vendor_id\")"),
            "the vendor link must be the vendor_id column V41 adds");

        /* And the flight row has to name the airline, not only print it. */
        String dto = Files.readString(
            ROOT.resolve("Safari/SafariDay/SafariDayFlight/DTOs/SafariDayFlightDTO.java"));
        assertTrue(dto.contains("private String airlineId;"),
            "the flight row carries only an airline NAME, so nothing can look up who to pay");
    }

    @Test
    @DisplayName("the column the mapping expects is the column the migration makes")
    void theMigrationMatchesTheMapping() throws IOException {
        /*
         * ddl-auto=validate compares against Hibernate's derived type, not against what looks
         * right: a Long id maps to bigint, and a deploy died once already over char versus
         * varchar. Cheap to assert, expensive to find out from a rolled-back release.
         */
        String sql = Files.readString(
            Path.of("src/main/resources/db/migration/V41__airline_vendor.sql"));
        assertTrue(sql.contains("ADD COLUMN vendor_id BIGINT NULL"),
            "a @ManyToOne to Vendor, whose id is a Long, validates against bigint: " + sql);
        assertTrue(sql.contains("REFERENCES vendors (id)"),
            "without the foreign key a deleted vendor leaves the airline pointing at nothing");
    }
}
