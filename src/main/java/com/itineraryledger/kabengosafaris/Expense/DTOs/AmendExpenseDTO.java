package com.itineraryledger.kabengosafaris.Expense.DTOs;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Why a bill that was already agreed is being corrected.
 *
 * <p>One field, and it carries the whole weight of the endpoint. Reopening a paid bill is the
 * one write here that touches a settled figure, so the reason goes on the audit entry and into
 * the bill's own notes, where the next person reading a changed total can find out what moved
 * it. Validated in the service rather than with {@code @NotBlank}: binding runs before the
 * method body, and a bean-validation failure answers with a field error instead of the
 * sentence that tells somebody what to do about it.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AmendExpenseDTO {

    /** "Supplier reissued INV-3848 at USD 2,080 after the late check-out was agreed." */
    private String reason;
}
