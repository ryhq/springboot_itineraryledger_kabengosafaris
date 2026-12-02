package com.itineraryledger.kabengosafaris.Quote.QuoteDay.DTOs;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.itineraryledger.kabengosafaris.Itinerary.ItineraryDay.ItineraryDayPark.Entity.ItineraryDayPark.ParkEntryType;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One quote day with everything on it: its parks (with their fees and
 * activities), its stays and its own activities.
 *
 * The field names deliberately match FullItineraryDTO's day tree. The
 * configuration screen is the same screen for both - a quote's days ARE the
 * itinerary's days, copied at the moment it was priced - so the two payloads
 * being the same shape is what lets one component serve both instead of two
 * that drift apart.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuoteDayTreeDTO {

    private String id;
    private Integer dayNumber;

    /** The calendar date this day falls on; null when the quote carries no start date. */
    private java.time.LocalDate date;

    private String dayTag;
    private String title;
    private String description;
    private String morningActivities;
    private String afternoonActivities;
    private String eveningActivities;
    private String wildlifeHighlights;
    private String scenicHighlights;
    private String specialNotes;
    private String startLocation;
    private String endLocation;
    private Integer distanceKm;
    private Boolean isOvernight;
    private String mealsIncluded;
    private String internalNotes;
    private LocalDateTime createdAt;

    private List<DayActivityDTO> activities;
    private List<DayAccommodationDTO> accommodations;
    private List<DayParkDTO> parks;
    private List<DayFlightDTO> flights;

    /**
     * A flight on this day of the quote.
     *
     * <p>This is the tree the day workspace reads, so anything the panel shows for a flight has to
     * be here. It was the last place flights were missing, and the symptom was silent: the section
     * rendered, the endpoints worked, and every quote simply reported no flights.
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DayFlightDTO {
        private String id;
        private String flightRouteId;
        private String flightFareId;
        /** The carrier itself. The same reasoning as the safari tree: a name cannot be acted on. */
        private String airlineId;
        private String airlineName;
        private String sectorLabel;
        private String etd;
        private String eta;
        private String departureLabel;
        private String displayName;
        private Integer passengerCount;
        private Boolean isAlternative;
        private Boolean isIncludedInPrice;
        private String markupType;
        private BigDecimal markupValue;
        private String markupSource;
        private Integer sortOrder;
        private String notes;
        private BigDecimal sellingPerAdult;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DayActivityDTO {
        private String id;
        private String activityId;
        private String activityName;
        private String activitySlug;
        private Integer sortOrder;
        private BigDecimal durationHours;
        private String startTime;
        private String endTime;
        private String notes;
        private Boolean isIncludedInPrice;
        private Boolean isOptional;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DayAccommodationDTO {
        private String id;
        private String accommodationId;
        private String accommodationName;
        private String accommodationSlug;
        private String roomTypeId;
        private String roomTypeName;
        private Integer roomTypeMaxOccupancy;
        private Integer roomTypeMinOccupancy;
        private String roomStandardId;
        private String roomStandardName;
        private String boardTypeId;
        private String boardTypeName;
        private Integer roomCount;
        private Boolean isAlternative;
        private String notes;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DayParkDTO {
        private String id;
        private String parkId;
        private String parkName;
        private String parkSlug;
        private ParkEntryType entryType;
        private String entryTypeDisplayName;
        private Integer sortOrder;
        private String arrivalTime;
        private String departureTime;
        private String notes;

        private List<ParkActivityDTO> activities;
        private List<ParkTariffDTO> tariffs;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ParkActivityDTO {
        private String id;
        private String activityId;
        private String activityName;
        private Integer sortOrder;
        private BigDecimal durationHours;
        private String startTime;
        private String endTime;
        private String notes;
        private Boolean isIncludedInPrice;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ParkTariffDTO {
        private String id;
        private String tariffId;
        private String tariffName;
        private String notes;
        private Boolean isIncludedInPrice;
    }
}
