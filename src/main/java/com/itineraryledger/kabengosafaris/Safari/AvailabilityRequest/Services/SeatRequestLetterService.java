package com.itineraryledger.kabengosafaris.Safari.AvailabilityRequest.Services;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import com.itineraryledger.kabengosafaris.EmailEvent.Services.EmailTemplateRenderer;
import com.itineraryledger.kabengosafaris.Flight.Entity.Airline;
import com.itineraryledger.kabengosafaris.Flight.Entity.Airstrip;
import com.itineraryledger.kabengosafaris.Flight.Entity.FlightFare;
import com.itineraryledger.kabengosafaris.Flight.Entity.FlightRoute;
import com.itineraryledger.kabengosafaris.Flight.Repository.AirlineRepository;
import com.itineraryledger.kabengosafaris.Response.ApiResponse;
import com.itineraryledger.kabengosafaris.Safari.AvailabilityRequest.Entity.AvailabilityRequest;
import com.itineraryledger.kabengosafaris.Safari.AvailabilityRequest.Entity.AvailabilityRequestStay;
import com.itineraryledger.kabengosafaris.Safari.Entity.Safari;
import com.itineraryledger.kabengosafaris.Safari.Repository.SafariRepository;
import com.itineraryledger.kabengosafaris.Safari.SafariDay.SafariDayFlight.Entity.SafariDayFlight;
import com.itineraryledger.kabengosafaris.Safari.SafariDay.SafariDayFlight.Repository.SafariDayFlightRepository;
import com.itineraryledger.kabengosafaris.Safari.SafariPax.Services.PaxSummaryService;
import com.itineraryledger.kabengosafaris.Security.IdObfuscator;
import com.itineraryledger.kabengosafaris.Vendor.Entity.Vendor;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Asking an airline for seats: the letter, and who it goes to.
 *
 * <p>Its own service rather than a branch inside the availability letter, because almost nothing
 * carries over. A camp is asked about check-in, nights, rooms and board; a carrier is asked about a
 * date, a sector, a departure and a number of seats, and answers with a fare, a baggage allowance
 * and a ticketing deadline. The one thing both need - who is travelling - is shared through
 * {@link PaxSummaryService}, which is why that moved out of the other letter.
 *
 * <p>The unit of the ask is the AIRLINE, not the sector. A trip flying out on Monday and back on
 * Friday is one conversation with one reservations desk about two flights, exactly as a lodge
 * holding two separate blocks is one conversation about both. Asking per sector would mean two
 * letters, two threads and two chases for one booking.
 *
 * <p>An airline keeps no address of its own: the supplier record it is linked to is the thing that
 * gets paid and the thing that gets written to. A carrier with no vendor behind it therefore cannot
 * be asked, and the refusal says so rather than sending nowhere.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class SeatRequestLetterService {

    private final SafariRepository safariRepository;
    private final AirlineRepository airlineRepository;
    private final SafariDayFlightRepository flightRepository;
    private final PaxSummaryService paxSummary;
    private final EmailTemplateRenderer templateRenderer;
    private final IdObfuscator idObfuscator;

    private static final String EVENT = "SEAT_REQUEST";
    private static final String CHASE_EVENT = "SEAT_REQUEST_CHASE";
    private static final DateTimeFormatter SLASH = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("d MMM yyyy");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    @Value("${app.company.name:}")
    private String brandName;

    @Value("${app.brand.accent:#1c7a58}")
    private String accentColor;

    /* ------------------------------------------------------------ the first letter */

    public ResponseEntity<ApiResponse<?>> preview(String safariIdObfuscated, String airlineIdObfuscated,
                                                  List<String> flightIdsObfuscated) {
        try {
            Long safariId = idObfuscator.decodeId(safariIdObfuscated);
            Safari safari = safariId == null ? null : safariRepository.findById(safariId).orElse(null);
            if (safari == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                    ApiResponse.error(404, "Safari not found", "SAFARI_NOT_FOUND"));
            }

            Long airlineId = idObfuscator.decodeId(airlineIdObfuscated);
            Airline airline = airlineId == null ? null : airlineRepository.findById(airlineId).orElse(null);
            if (airline == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                    ApiResponse.error(404, "Airline not found", "AIRLINE_NOT_FOUND"));
            }

            List<SafariDayFlight> flights = resolveFlights(safariId, flightIdsObfuscated);
            if (flights == null) {
                return ResponseEntity.badRequest().body(ApiResponse.error(400,
                    "One of those sectors does not belong to this safari", "FLIGHT_NOT_ON_SAFARI"));
            }
            if (flights.isEmpty()) {
                return ResponseEntity.badRequest().body(ApiResponse.error(400,
                    "There are no sectors to ask about", "NO_FLIGHTS"));
            }
            flights.sort((a, b) -> dayOf(a).compareTo(dayOf(b)));

            PaxSummaryService.Summary pax = paxSummary.of(safari.getId());
            String to = addressOf(airline);

            Map<String, String> variables = new HashMap<>();
            variables.put("greetingName", greetingName(airline));
            variables.put("brandName", brandName);
            variables.put("airlineName", airline.getName() != null ? airline.getName() : "your airline");
            variables.put("firstDeparture", dayOf(flights.get(0)).format(SLASH));
            variables.put("lastDeparture", dayOf(flights.get(flights.size() - 1)).format(SLASH));
            variables.put("sectorCount", String.valueOf(flights.size()));
            variables.put("seatCount", seatCount(flights, pax.total()));
            variables.put("paxBreakdown", pax.text());
            variables.put("sectors", sectorLines(flights, pax.total()));
            variables.put("reference", reference(safari));
            variables.put("accentColor", accentColor);

            String html = templateRenderer.renderTemplate(EVENT, variables);

            Map<String, Object> response = new HashMap<>();
            response.put("subject", subject(airline, flights));
            response.put("html", html);
            response.put("to", to);
            /*
             * No Cc. A lodge is written to with its group copied in because the branch often has no
             * address of its own; a carrier has exactly one reservations desk, and inventing a
             * second recipient out of the supplier record would copy in the accounts department.
             */
            response.put("cc", List.of());
            /*
             * The address belongs to the SUPPLIER record rather than to the carrier, which is worth
             * saying: it is the difference between "we have an address" and "we have the right one".
             */
            response.put("supplierName", airline.getVendor() != null ? airline.getVendor().getName() : null);
            return ResponseEntity.ok(ApiResponse.success(200, "Seat request letter rendered", response));
        } catch (IllegalArgumentException | IllegalStateException bad) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400,
                "The seat request template could not be rendered: " + bad.getMessage(),
                "SEAT_REQUEST_TEMPLATE_UNUSABLE"));
        } catch (Exception e) {
            log.error("Error rendering the seat request letter", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                ApiResponse.error(500, "Failed to render the seat request letter", "SEAT_REQUEST_LETTER_FAILED"));
        }
    }

    /* ------------------------------------------------------------------- the chase */

    /**
     * The chase body and subject for a seat request.
     *
     * <p>Returns only what differs from the accommodation chase; the envelope - who it goes to,
     * what is quoted underneath, which message it threads below - is identical for both and stays
     * where it was, in {@link AvailabilityLetterService}.
     */
    public record ChaseBody(String subject, String html, String fallbackTo) {}

    public ChaseBody chaseBody(AvailabilityRequest request) {
        Airline airline = request.getAirline();
        Safari safari = request.getSafari();

        List<SafariDayFlight> flights = new ArrayList<>();
        List<LocalDate> dates = new ArrayList<>();
        for (AvailabilityRequestStay covered : request.getStays()) {
            if (covered.getNightDate() != null) dates.add(covered.getNightDate());
            if (covered.getFlight() != null) flights.add(covered.getFlight());
        }
        dates.sort(LocalDate::compareTo);
        if (dates.isEmpty()) {
            throw new IllegalArgumentException(
                "That request records no sectors, so there is nothing to chase about");
        }
        flights.sort((a, b) -> dayOf(a).compareTo(dayOf(b)));

        PaxSummaryService.Summary pax = paxSummary.of(safari.getId());
        long waited = request.getSentAt() == null
            ? 0 : Duration.between(request.getSentAt(), LocalDateTime.now()).toDays();
        String askedOn = request.getSentAt() != null
            ? request.getSentAt().toLocalDate().format(SLASH) : "an earlier date";

        Map<String, String> variables = new HashMap<>();
        variables.put("greetingName", greetingName(airline));
        variables.put("brandName", brandName);
        variables.put("airlineName", airline != null && airline.getName() != null
            ? airline.getName() : "your airline");
        variables.put("askedOn", askedOn);
        variables.put("waitingDays", waited <= 1 ? "a day" : waited + " days");
        variables.put("firstDeparture", dates.get(0).format(SLASH));
        variables.put("sectorCount", String.valueOf(dates.size()));
        variables.put("seatCount", seatCount(flights, pax.total()));
        variables.put("sectors", flights.isEmpty()
            /* the rows may be gone; the request still knows what it asked for in words */
            ? "<li style=\"margin: 2px 0\">As per our request of " + askedOn + "</li>"
            : sectorLines(flights, pax.total()));
        variables.put("reference", reference(safari));
        variables.put("accentColor", accentColor);

        String html = templateRenderer.renderTemplate(CHASE_EVENT, variables);

        String subject;
        if (request.getSubject() != null && !request.getSubject().isBlank()) {
            subject = request.getSubject().toLowerCase().startsWith("re:")
                ? request.getSubject() : "Re: " + request.getSubject();
        } else {
            subject = "Re: Seat Request | " + variables.get("airlineName")
                + " | " + dates.size() + " sector" + (dates.size() == 1 ? "" : "s")
                + " from " + dates.get(0).format(SHORT);
        }
        return new ChaseBody(subject, html, addressOf(airline));
    }

    /* ------------------------------------------------------------------- the pieces */

    /**
     * The sectors, one line each.
     *
     * <p>Every line carries its own date. A carrier reading a single date at the top and quoting
     * one way for a return trip is the mistake this shape exists to prevent, and it is not one
     * anybody notices until the guests are at the airstrip.
     */
    private String sectorLines(List<SafariDayFlight> flights, int paxTotal) {
        StringBuilder out = new StringBuilder();
        for (SafariDayFlight flight : flights) {
            FlightRoute route = flight.getFlightRoute();
            FlightFare fare = flight.getFlightFare();
            int seats = flight.getPassengerCount() != null ? flight.getPassengerCount() : paxTotal;

            out.append("<li style=\"margin: 2px 0\"><span style=\"color: #6b7280\">")
               .append(dayOf(flight).format(SLASH))
               .append("</span> &ndash; <strong style=\"color: #111827\">")
               .append(escape(routeText(route)))
               .append("</strong> <span style=\"color: #6b7280\">&middot; ")
               .append(escape(departureText(fare)))
               .append(" &middot; ").append(seats).append(seats == 1 ? " seat" : " seats")
               .append("</span></li>");
        }
        return out.toString();
    }

    /** "Arusha (ARS) to Zanzibar (ZNZ)" - the airstrip names, because a code alone is a guess. */
    private String routeText(FlightRoute route) {
        if (route == null) return "Sector to be confirmed";
        return airstripText(route.getOriginAirstrip()) + " to " + airstripText(route.getDestinationAirstrip());
    }

    private String airstripText(Airstrip airstrip) {
        if (airstrip == null) return "?";
        if (airstrip.getName() == null) return airstrip.getCode() != null ? airstrip.getCode() : "?";
        return airstrip.getCode() == null
            ? airstrip.getName() : airstrip.getName() + " (" + airstrip.getCode() + ")";
    }

    /**
     * The departure, or an honest admission that we have not picked one.
     *
     * <p>A sector priced off the cheapest live fare has no departure chosen yet, which is normal
     * while a trip is being planned. Inventing one would get a quote for a flight nobody asked for.
     */
    private String departureText(FlightFare fare) {
        if (fare == null) return "departure to be advised";
        if (fare.getEtd() != null) {
            return fare.getEta() != null
                ? fare.getEtd().format(CLOCK) + " - " + fare.getEta().format(CLOCK)
                : fare.getEtd().format(CLOCK);
        }
        return fare.getDepartureLabel() != null ? fare.getDepartureLabel() : "departure to be advised";
    }

    /**
     * Seats on the busiest sector, not the sum of every sector.
     *
     * <p>Two people flying out and back need two seats, twice - never four. The per-sector counts
     * are in the list below it; this is the headline figure a reservations desk reads first.
     */
    private String seatCount(List<SafariDayFlight> flights, int paxTotal) {
        int most = 0;
        for (SafariDayFlight flight : flights) {
            most = Math.max(most, flight.getPassengerCount() != null
                ? flight.getPassengerCount() : paxTotal);
        }
        if (most == 0) most = paxTotal;
        return most + (most == 1 ? " Seat" : " Seats");
    }

    private String subject(Airline airline, List<SafariDayFlight> flights) {
        LocalDate first = dayOf(flights.get(0));
        return "Seat Request | " + (airline.getName() != null ? airline.getName() : "Flights")
            + " | " + flights.size() + " sector" + (flights.size() == 1 ? "" : "s")
            + " from " + first.format(SHORT);
    }

    /**
     * The sectors named, checked against the safari they claim to be on.
     *
     * <p>Null when one of them belongs somewhere else - without the check an id from another trip
     * would attach a request to seats nobody asked about, and the guard would then hide a carrier
     * that had never been written to.
     */
    private List<SafariDayFlight> resolveFlights(Long safariId, List<String> obfuscated) {
        List<SafariDayFlight> flights = new ArrayList<>();
        for (String id : obfuscated == null ? List.<String>of() : obfuscated) {
            Long flightId = idObfuscator.decodeId(id);
            SafariDayFlight flight = flightId == null ? null : flightRepository.findById(flightId).orElse(null);
            if (flight == null || flight.getSafariDay() == null
                || flight.getSafariDay().getSafari() == null
                || !flight.getSafariDay().getSafari().getId().equals(safariId)) {
                return null;
            }
            flights.add(flight);
        }
        return flights;
    }

    /** The day the sector flies on; LocalDate.MIN sorts an undated day first rather than crashing. */
    private LocalDate dayOf(SafariDayFlight flight) {
        LocalDate date = flight.getSafariDay() != null ? flight.getSafariDay().getActualDate() : null;
        return date != null ? date : LocalDate.MIN;
    }

    /** The supplier record behind the carrier - the only address an airline has. */
    public String addressOf(Airline airline) {
        Vendor vendor = airline == null ? null : airline.getVendor();
        String email = vendor == null ? null : vendor.getEmail();
        return email == null || email.isBlank() ? null : email.trim();
    }

    /**
     * "Dear Glory" when the supplier record names a person, "Dear Reservations Team" otherwise.
     *
     * <p>Same rule as the lodge letter, applied to the vendor's contact person: greeting a carrier
     * as "Dear Bookings Department" is worse than not using a name at all.
     */
    private String greetingName(Airline airline) {
        Vendor vendor = airline == null ? null : airline.getVendor();
        String contact = vendor == null ? null : vendor.getContactPerson();
        if (contact == null || contact.isBlank() || contact.contains("@")) return "Reservations Team";
        String lower = contact.toLowerCase();
        String[] jobWords = {"reserv", "general", "info", "sales", "enquir", "inquir", "booking", "team",
            "office", "management", "support", "billing", "account", "admin", "front", "desk", "contact",
            "manager", "department", "ticket", "operations"};
        for (String word : jobWords) {
            if (lower.contains(word)) return "Reservations Team";
        }
        return contact.trim().split("\\s+")[0];
    }

    private String reference(Safari safari) {
        List<String> parts = new ArrayList<>();
        if (safari != null && safari.getCode() != null) parts.add(safari.getCode());
        if (safari != null && safari.getName() != null) parts.add(safari.getName());
        return String.join(" | ", parts);
    }

    private String escape(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
