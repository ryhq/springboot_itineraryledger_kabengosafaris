package com.itineraryledger.kabengosafaris.Safari.AvailabilityRequest.DTOs;

import java.util.List;

import lombok.Data;

/**
 * Recording an ask that has just gone out.
 *
 * Written AFTER the message is sent, never before: a request row for mail that failed to leave
 * would tell the next person the supplier has been chased when nobody has heard from us.
 *
 * <p>It carries one of two subjects - a property and its nights, or an airline and its sectors -
 * and the service refuses anything else. The pairing is checked THERE rather than with bean
 * validation, because {@code @Valid} runs during binding and could only say "accommodationId must
 * not be blank" about a perfectly good seat request.
 */
@Data
public class CreateAvailabilityRequestDTO {

    /** Set for a property. Mutually exclusive with airlineId. */
    private String accommodationId;

    /** Set for a carrier. Mutually exclusive with accommodationId. */
    private String airlineId;

    /** Our sent copy - the thread this ask lives in. */
    private String emailMessageId;
    private String emailAccountId;

    private String toAddress;
    private List<String> ccAddresses;
    /** invisible to everyone on the message, which is precisely why it is recorded */
    private List<String> bccAddresses;
    private String subject;

    /** The stay rows this covered - obfuscated ids of safari_day_accommodation. */
    private List<String> stayIds;

    /** The sectors this covered - obfuscated ids of safari_day_flight. */
    private List<String> flightIds;

    private String notes;
}
