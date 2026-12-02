package com.itineraryledger.kabengosafaris.Flight;

import com.itineraryledger.kabengosafaris.Flight.CostEstimation.DayFlightDTOMapper;
import com.itineraryledger.kabengosafaris.Flight.Entity.Airline;
import com.itineraryledger.kabengosafaris.Flight.Entity.Airstrip;
import com.itineraryledger.kabengosafaris.Flight.Entity.FlightRoute;
import com.itineraryledger.kabengosafaris.Itinerary.DTOs.FullItineraryDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A flight row names its carrier by id, not only by the carrier's name.
 *
 * <p>A name is enough to READ a row and no use at all to act on one. Two gestures on the day
 * screen need the airline itself: billing a sector has to find the supplier behind the carrier,
 * and asking one for seats has to find its address. The day tree carried {@code airlineName} and
 * nothing to look it up by.
 *
 * <p>Neither failure said anything. The Bill drawer simply opened with no vendor chosen, which
 * looks exactly like a carrier that has no supplier record yet. The seat request was worse: it
 * groups a trip's sectors by airline, so with no id to group on it found no carriers at all and
 * drew no Flights section - a feature that had shipped, deployed and was invisible, with no error
 * in the console and nothing on screen to say a row had been dropped.
 *
 * <p>Which is why this tests the mapper rather than the screen. Three day trees - itinerary, quote
 * and safari - map a flight the same way, and the one they share is the place a missing field
 * stays missing in all three.
 */
class ARowCarriesItsCarriersIdTest {

    @Test
    @DisplayName("the shared mapper encodes the airline's id beside its name")
    void theMapperCarriesBoth() {
        Airline airExcel = new Airline();
        airExcel.setId(42L);
        airExcel.setName("Air Excel");

        FullItineraryDTO.DayFlightDTO row = DayFlightDTOMapper.map(
            new DayFlightDTOMapper.LineValues(7L, 2, 0, null, false, true),
            route(airExcel, "ARS", "ZNZ"),
            null,
            null,
            id -> "enc-" + id);

        assertEquals("Air Excel", row.getAirlineName(), "the name was already there");
        assertNotNull(row.getAirlineId(),
            "the row names its carrier and gives nothing to look it up by, so a bill cannot find "
                + "the supplier behind it and a seat request cannot group this trip's sectors by "
                + "the carrier that flies them");
        assertEquals("enc-42", row.getAirlineId(),
            "the id must be obfuscated like every other id that leaves this application");
    }

    @Test
    @DisplayName("a sector with no carrier on it says so rather than failing")
    void anUnattachedSectorIsNotAnError() {
        /* A route always has an airline today. It is nullable, and a null here used to be the
         * difference between an empty field and a 500 on the whole day tree. */
        FullItineraryDTO.DayFlightDTO row = DayFlightDTOMapper.map(
            new DayFlightDTOMapper.LineValues(7L, 2, 0, null, false, true),
            route(null, "ARS", "ZNZ"),
            null,
            null,
            id -> "enc-" + id);

        assertEquals(null, row.getAirlineId());
        assertEquals(null, row.getAirlineName());
    }

    @Test
    @DisplayName("every day tree's flight row offers the id, not only the one that needed it first")
    void noTreeIsLeftBehind() throws IOException {
        /*
         * The safari tree is where billing and asking happen, so it is the one that was fixed
         * first. A quote's day screen renders through the same component with the same TypeScript
         * interface, and a field present on one tree and absent from the other is how somebody
         * later concludes the panel is broken.
         */
        List<String> missing = new ArrayList<>();
        for (Path dto : List.of(
                Path.of("src/main/java/com/itineraryledger/kabengosafaris/Itinerary/DTOs/FullItineraryDTO.java"),
                Path.of("src/main/java/com/itineraryledger/kabengosafaris/Quote/QuoteDay/DTOs/QuoteDayTreeDTO.java"))) {
            String body = Files.readString(dto);
            int flight = body.indexOf("class DayFlightDTO");
            assertTrue(flight > 0, dto.getFileName() + " has no DayFlightDTO any more");
            String section = body.substring(flight, Math.min(body.length(), flight + 2500));
            if (!section.contains("private String airlineId;")) {
                missing.add(dto.getFileName() + "'s DayFlightDTO carries airlineName with no airlineId");
            }
        }
        assertTrue(missing.isEmpty(), String.join("\n  ", missing));
    }

    private static FlightRoute route(Airline airline, String from, String to) {
        Airstrip origin = new Airstrip();
        origin.setCode(from);
        Airstrip destination = new Airstrip();
        destination.setCode(to);

        FlightRoute route = new FlightRoute();
        route.setId(9L);
        route.setAirline(airline);
        route.setOriginAirstrip(origin);
        route.setDestinationAirstrip(destination);
        return route;
    }
}
