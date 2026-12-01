package com.itineraryledger.kabengosafaris.Expense.Enums;

import lombok.Getter;

/**
 * The kinds of thing on a safari day that a bill can be paying for.
 *
 * Five, because five different records charge money: a night somewhere, entry to
 * a park, an activity inside a park, an activity that belongs to the day itself
 * rather than to any park (the fuel for a game drive, a guide's allowance), and a
 * seat on a flight.
 *
 * <p>FLIGHT was missing for as long as flights have been priced. A sector was sold
 * to the client correctly - it reaches the cost estimate as its own line and its own
 * {@code flightsSto} total - and then the carrier's invoice had nowhere to attach.
 * The money still went out, through a bill pointing at the trip and at nothing on
 * it, so the flight row could never say it was covered, nothing stopped it being
 * paid twice, and the margin landed on the trip instead of on the day. A line that
 * can be charged for and not billed for is worse than one the system does not know
 * about, because the half that works makes it look handled.
 */
@Getter
public enum ExpenseSubjectType {

    ACCOMMODATION("Stay", "A night at a property, on one day of the trip"),
    PARK("Park fee", "Entry, conservation or concession charges for one park visit"),
    PARK_ACTIVITY("Activity in a park", "Something done inside a park on one day"),
    DAY_ACTIVITY("Day activity", "An activity tied to the day rather than to a park"),
    FLIGHT("Flight", "A seat on one sector, on one day of the trip");

    private final String displayName;
    private final String description;

    ExpenseSubjectType(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }
}
