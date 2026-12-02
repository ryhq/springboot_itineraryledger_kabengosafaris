package com.itineraryledger.kabengosafaris.Safari.AvailabilityRequest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A flight is asked about the way a room is, and the three ways that went wrong.
 *
 * <p>A seat on a scheduled sector is the same errand as a bed: write to the supplier, wait, chase,
 * record the answer. It was the one thing on a day that could be priced and billed but never
 * asked for, so Air Excel's seats were held by somebody remembering to telephone - a record that
 * lives in one person's head.
 *
 * <p>Making one record serve both subjects is cheap and has three sharp edges, each of which fails
 * silently. They are pinned here because none of them produces an error anywhere: the ask simply
 * does not happen, or happens twice.
 */
class ASeatIsAskedForLikeARoomTest {

    private static final Path ROOT = Path.of("src/main/java/com/itineraryledger/kabengosafaris");
    private static final Path SCHEMAS = Path.of("src/main/resources/schemas/email-events");

    private static final Path SPECIFICATION =
        ROOT.resolve("Safari/AvailabilityRequest/Services/AvailabilityRequestSpecification.java");
    private static final Path REQUEST_SERVICE =
        ROOT.resolve("Safari/AvailabilityRequest/Services/AvailabilityRequestService.java");
    private static final Path SEAT_LETTERS =
        ROOT.resolve("Safari/AvailabilityRequest/Services/SeatRequestLetterService.java");

    @Test
    @DisplayName("searching the chase list does not quietly drop every seat request")
    void bothSuppliersAreJoinedLeft() throws IOException {
        /*
         * root.get("accommodation") is an INNER join. It was harmless while every request had a
         * property; the moment one could name an airline instead, typing anything into the search
         * box would have excluded every seat request from the results - with no error, no empty
         * state and nothing to say a row had been left out.
         */
        String source = Files.readString(SPECIFICATION);
        String keyword = methodBody(source, "keyword");

        assertTrue(keyword.contains("JoinType.LEFT"),
            "the keyword search dereferences a supplier without a LEFT join, so a request whose "
                + "accommodation is null - which every seat request is - matches nothing:\n" + keyword);
        assertFalse(keyword.contains("root.get(\"accommodation\")"),
            "root.get(\"accommodation\") inside the keyword search is an inner join; use the "
                + "explicit LEFT join beside it");
        assertTrue(keyword.contains("carrier.get(\"name\")"),
            "the airline's name is not searched, so the one word somebody remembers about a seat "
                + "request - who it went to - finds nothing");
    }

    @Test
    @DisplayName("a sector says it has been asked about, on the row and on the record")
    void theCoverageCarriesTheFlight() throws IOException {
        String source = Files.readString(REQUEST_SERVICE);
        String coverage = methodBody(source, "coverage");

        /*
         * The day screen filters coverage rows by flightId. A row that carried only stayId would
         * leave every sector reading "never asked", which is precisely the state that makes
         * somebody write to a carrier twice.
         */
        assertTrue(coverage.contains("\"flightId\""),
            "the coverage payload has no flightId, so a flight row can never find its own ask:\n"
                + coverage);
        assertTrue(coverage.contains("night.getStay() == null && night.getFlight() == null"),
            "the coverage loop still skips every row without a stay, which drops all of them");
    }

    @Test
    @DisplayName("recording an ask moves the sectors out of 'not yet requested'")
    void theSectorsSayTheyHaveBeenAsked() throws IOException {
        String create = methodBody(Files.readString(REQUEST_SERVICE), "create");

        assertTrue(create.contains("BookingStatus.REQUESTED"),
            "the sectors are left on PENDING after the letter goes, so the badge on the row keeps "
                + "reading 'Not yet requested' - the only place anybody looks");
        assertTrue(create.contains("flightRepository.saveAll(flights)"),
            "the status change is never written");
    }

    @Test
    @DisplayName("the seat letters are supplied every variable they declare as required")
    void nothingTheTemplateDemandsIsMissing() throws IOException {
        /*
         * A required variable the sender does not supply stops the render, and the render happens
         * inside a path whose only reaction is a logged warning. BOOKING_INQUIRY spent months like
         * that, failing for every inquiry ever received, because nobody was told.
         */
        String source = Files.readString(SEAT_LETTERS);
        Set<String> supplied = suppliedVariables(source);
        List<String> problems = new ArrayList<>();

        for (String schema : List.of("seat-request-schema.json", "seat-request-chase-schema.json")) {
            for (String required : requiredVariables(SCHEMAS.resolve(schema))) {
                if (!supplied.contains(required)) {
                    problems.add(schema + " requires {{" + required + "}} and "
                        + SEAT_LETTERS.getFileName() + " never puts it");
                }
            }
        }

        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /* ------------------------------------------------------------------ helpers */

    /** Every name passed to variables.put(...) anywhere in the file. */
    private static Set<String> suppliedVariables(String source) {
        Set<String> names = new LinkedHashSet<>();
        Matcher m = Pattern.compile("variables\\.put\\(\"([^\"]+)\"").matcher(source);
        while (m.find()) names.add(m.group(1));
        return names;
    }

    private static List<String> requiredVariables(Path schema) throws IOException {
        List<String> names = new ArrayList<>();
        JsonNode parsed = new ObjectMapper().readTree(Files.readString(schema));
        for (JsonNode variable : parsed) {
            if (variable.path("isRequired").asBoolean(false)) names.add(variable.path("name").asText());
        }
        return names;
    }

    /** A method's source, from its signature to the start of the next member. */
    private static String methodBody(String source, String name) {
        Matcher m = Pattern.compile("(public|private|static)[^\\n]*\\b" + name + "\\(").matcher(source);
        if (!m.find()) {
            throw new AssertionError(name + " is gone or renamed - if the behaviour moved, this "
                + "check has to move with it");
        }
        int start = m.start();
        Matcher next = Pattern.compile("\\n    (public|private|static|/\\*\\*)").matcher(source);
        int end = next.find(start + 10) ? next.start() : source.length();
        return source.substring(start, end);
    }
}
