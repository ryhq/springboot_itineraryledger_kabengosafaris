package com.itineraryledger.kabengosafaris.Expense.Services.ExpenseServices;

import com.itineraryledger.kabengosafaris.AuditLog.AuditLogAnnotation;
import com.itineraryledger.kabengosafaris.Expense.DTOs.UpdateExpenseDTO;
import com.itineraryledger.kabengosafaris.Expense.Entity.Expense;
import com.itineraryledger.kabengosafaris.Expense.Enums.ExpenseStatus;
import com.itineraryledger.kabengosafaris.Expense.Repository.ExpenseRepository;
import com.itineraryledger.kabengosafaris.Response.ApiResponse;
import com.itineraryledger.kabengosafaris.Safari.Entity.Safari;
import com.itineraryledger.kabengosafaris.Safari.Repository.SafariRepository;
import com.itineraryledger.kabengosafaris.Security.IdObfuscator;
import com.itineraryledger.kabengosafaris.User.User;
import com.itineraryledger.kabengosafaris.User.UserRepository;
import com.itineraryledger.kabengosafaris.Vendor.Entity.Vendor;
import com.itineraryledger.kabengosafaris.Vendor.Repository.VendorRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
@Transactional
public class ExpenseUpdateService {

    private final ExpenseRepository expenseRepository;
    private final VendorRepository vendorRepository;
    private final SafariRepository safariRepository;
    private final UserRepository userRepository;
    private final IdObfuscator idObfuscator;
    private final ExpenseGetService expenseGetService;
    private final ExpenseTotalsCalculationService totalsService;
    private final ExpenseStateTransitionService stateTransitionService;

    @AuditLogAnnotation(
        action = "UPDATE_EXPENSE",
        entityType = "EXPENSE",
        entityIdParamName = "idObfuscated",
        description = "Update expense details"
    )
    public ResponseEntity<ApiResponse<?>> updateExpense(String idObfuscated, UpdateExpenseDTO dto) {
        try {
            Long id = idObfuscator.decodeId(idObfuscated);
            Expense expense = expenseRepository.findById(id).orElse(null);
            if (expense == null) {
                return ResponseEntity.status(404).body(
                    ApiResponse.error(404, "Expense not found", "EXPENSE_NOT_FOUND"));
            }

            // Status transition handling first
            // the status arrives as a String so a blank can CLEAR it; parse it once
            com.itineraryledger.kabengosafaris.Expense.Enums.ExpenseStatus requestedStatus =
                dto.getStatus() == null || dto.getStatus().isBlank()
                    ? null
                    : com.itineraryledger.kabengosafaris.Expense.Enums.ExpenseStatus.valueOf(dto.getStatus().trim());
            if (dto.getStatus() != null && requestedStatus != expense.getStatus()) {
                if (expense.getStatus() != null && requestedStatus != null
                    && !expense.getStatus().canTransitionTo(requestedStatus)) {
                    return ResponseEntity.badRequest().body(
                        ApiResponse.error(400,
                            "Invalid status transition: " + expense.getStatus() + " to " + dto.getStatus(),
                            "INVALID_STATUS_TRANSITION"));
                }
                expense.setStatus(requestedStatus);
            }

            boolean lockedForEdit = !expense.isEditable() && dto.getStatus() == null;
            // Once not in DRAFT, only safe metadata fields are editable
            if (!lockedForEdit) {
                if (dto.getTitle() != null) expense.setTitle(dto.getTitle().trim());
                if (dto.getDescription() != null) expense.setDescription(trimToNull(dto.getDescription()));
                if (dto.getExpenseDate() != null) expense.setExpenseDate(dto.getExpenseDate());
                if (dto.getDueDate() != null) expense.setDueDate(dto.getDueDate());
                if (dto.getReferenceNumber() != null) expense.setReferenceNumber(trimToNull(dto.getReferenceNumber()));
                if (dto.getTaxPercentage() != null) expense.setTaxPercentage(dto.getTaxPercentage());

                if (dto.getVendorId() != null && !dto.getVendorId().isBlank()) {
                    Long vid = idObfuscator.decodeId(dto.getVendorId());
                    Vendor vendor = vendorRepository.findById(vid).orElse(null);
                    if (vendor == null) {
                        return ResponseEntity.badRequest().body(
                            ApiResponse.error(400, "Vendor not found", "VENDOR_NOT_FOUND"));
                    }
                    expense.setVendor(vendor);
                }

                if (dto.getSafariId() != null) {
                    if (dto.getSafariId().isBlank()) {
                        expense.setSafari(null);   // detach
                    } else {
                        Long sid = idObfuscator.decodeId(dto.getSafariId());
                        Safari safari = safariRepository.findById(sid).orElse(null);
                        if (safari == null) {
                            return ResponseEntity.badRequest().body(
                                ApiResponse.error(400, "Safari not found", "SAFARI_NOT_FOUND"));
                        }
                        expense.setSafari(safari);
                    }
                }
            }

            // Always-editable fields (regardless of status)
            if (dto.getInternalNotes() != null) expense.setInternalNotes(trimToNull(dto.getInternalNotes()));
            if (dto.getIsActive() != null) expense.setIsActive(dto.getIsActive());

            expense.setUpdatedBy(getCurrentUser());
            expense = expenseRepository.save(expense);

            // Recalculate when tax % changes (line items unchanged here)
            if (dto.getTaxPercentage() != null) {
                totalsService.recalculateTotals(expense);
            }

            return ResponseEntity.ok(ApiResponse.success(200, "Expense updated successfully",
                    expenseGetService.toDTO(expense)));
        } catch (Exception e) {
            log.error("Error updating expense", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                ApiResponse.error(500, "Failed to update expense: " + e.getMessage(),
                        "EXPENSE_UPDATE_FAILED"));
        }
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }

    private User getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !"anonymousUser".equals(authentication.getPrincipal())) {
            Object principal = authentication.getPrincipal();
            if (principal instanceof User user) {
                return userRepository.findById(user.getId()).orElse(null);
            }
        }
        return null;
    }

    /**
     * Draft to recorded: the moment a bill becomes a real liability.
     *
     * Its own act rather than a status field on the form, exactly like cancelling, because it is a
     * decision and not a detail: up to here the bill is a sketch whose figures are still moving,
     * and afterwards it is money the company owes, which is why a payment may attach to it.
     *
     * <p>This endpoint existed nowhere before, and the payment service told people to use it. A
     * bill created as a draft could take no payment and reach no other state, so the only way out
     * of the one live bill on Jatelo was to cancel it. The refusal was right and unreachable, which
     * is worse than either.
     *
     * <p>A bill with nothing on it is refused, because that is the substance behind the rule: a
     * draft is not blocked for being a draft, it is blocked for having no settled figure to pay.
     */
    @Transactional
    public ResponseEntity<ApiResponse<?>> markRecorded(String idObfuscated) {
        try {
            Long id = idObfuscator.decodeId(idObfuscated);
            if (id == null) {
                return ResponseEntity.badRequest().body(
                    ApiResponse.error(400, "Invalid bill id", "INVALID_ID"));
            }
            Expense expense = expenseRepository.findById(id).orElse(null);
            if (expense == null) {
                return ResponseEntity.status(404).body(
                    ApiResponse.error(404, "Bill not found", "EXPENSE_NOT_FOUND"));
            }
            if (expense.getStatus() == ExpenseStatus.CANCELLED) {
                return ResponseEntity.badRequest().body(
                    ApiResponse.error(400,
                        "This bill is cancelled. Reopen it first.", "EXPENSE_CANCELLED"));
            }
            if (expense.getStatus() != ExpenseStatus.DRAFT) {
                /* Already past the draft. Saying so beats a 400 nobody can act on. */
                return ResponseEntity.ok(ApiResponse.success(200,
                    "This bill is already recorded", null));
            }
            if (!hasAnythingToPay(expense)) {
                return ResponseEntity.badRequest().body(
                    ApiResponse.error(400,
                        "This bill has no amount yet. Add its lines, or an amount, and recalculate "
                            + "the totals before recording it.",
                        "EXPENSE_HAS_NO_TOTAL"));
            }

            expense.setStatus(ExpenseStatus.RECORDED);
            expenseRepository.save(expense);

            /*
             * A bill that already holds payments is not merely RECORDED.
             *
             * Nothing reached here with payments on it until amending existed, so RECORDED was
             * always the whole truth. It is not any more: a corrected bill comes back through
             * this method carrying everything that was paid against it, and leaving it at
             * RECORDED would say nobody had paid. The payments decide, as they do everywhere
             * else, and for a first recording there are none and nothing moves.
             */
            stateTransitionService.recomputeStatus(expense.getId());

            return ResponseEntity.ok(ApiResponse.success(200,
                "Bill recorded. It can now take payments", null));
        } catch (Exception e) {
            log.error("Error recording bill", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                ApiResponse.error(500, "Failed to record the bill", "EXPENSE_RECORD_FAILED"));
        }
    }

    /**
     * Back to a draft, so a figure that turned out to be wrong can be corrected.
     *
     * <p>A bill freezes the moment it leaves DRAFT, and that is right: it is the record of what
     * was agreed, and a total nobody can edit is a total nobody can quietly rewrite. What the
     * rule did not allow for is the supplier changing their own mind. Spice Island reissued
     * INV-3848 at USD 2,080 after a late check-out was agreed, we paid the new figure, and the
     * bill was stuck at the old USD 1,560 with a balance of minus 520 and no way to touch it:
     * not through the line items, not through the totals, and not through the status, because
     * PAID transitions nowhere. The record was wrong and the system insisted on keeping it wrong.
     *
     * <p>So this is deliberately an act with a reason attached rather than an unlocked field.
     * It writes an audit entry saying who reopened which bill and why, it leaves every payment
     * alone, and recording the bill again settles the status from those payments. A correction
     * is visible; an editable total would not be.
     *
     * <p>Cancelled bills are refused, because "we do not owe this" is a different question from
     * "we owe a different amount", and the answer to the first one is already {@code reopen}.
     */
    @AuditLogAnnotation(
        action = "AMEND_EXPENSE",
        entityType = "EXPENSE",
        entityIdParamName = "idObfuscated",
        description = "Reopen a recorded bill so its figures can be corrected"
    )
    @Transactional
    public ResponseEntity<ApiResponse<?>> reopenForCorrection(String idObfuscated, String reason) {
        try {
            Long id = idObfuscator.decodeId(idObfuscated);
            if (id == null) {
                return ResponseEntity.badRequest().body(
                    ApiResponse.error(400, "Invalid bill id", "INVALID_ID"));
            }
            Expense expense = expenseRepository.findById(id).orElse(null);
            if (expense == null) {
                return ResponseEntity.status(404).body(
                    ApiResponse.error(404, "Bill not found", "EXPENSE_NOT_FOUND"));
            }
            if (expense.getStatus() == ExpenseStatus.CANCELLED) {
                return ResponseEntity.badRequest().body(
                    ApiResponse.error(400,
                        "This bill is cancelled, so there is nothing to correct. Reopen it first.",
                        "EXPENSE_CANCELLED"));
            }
            if (expense.getStatus() == ExpenseStatus.DRAFT) {
                /* Nothing to do, and saying so beats a 400 nobody can act on. */
                return ResponseEntity.ok(ApiResponse.success(200,
                    "This bill is already a draft and can be edited", null));
            }
            if (reason == null || reason.isBlank()) {
                return ResponseEntity.badRequest().body(
                    ApiResponse.error(400,
                        "Say why this bill is being corrected. A figure that changes after it was "
                            + "agreed needs a reason on the record.",
                        "EXPENSE_AMEND_REASON_REQUIRED"));
            }

            ExpenseStatus was = expense.getStatus();
            expense.setStatus(ExpenseStatus.DRAFT);
            expense.setInternalNotes(appendNote(expense.getInternalNotes(),
                "Reopened from " + was + " on " + java.time.LocalDate.now() + " to correct it: "
                    + reason.trim()));
            expenseRepository.save(expense);

            log.info("Expense {} reopened for correction, {} -> DRAFT: {}",
                expense.getExpenseCode(), was, reason.trim());

            return ResponseEntity.ok(ApiResponse.success(200,
                "Bill reopened as a draft. Correct its lines, then record it again - the payments "
                    + "on it are untouched and will settle its status.", null));
        } catch (Exception e) {
            log.error("Error reopening bill for correction", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                ApiResponse.error(500, "Failed to reopen the bill", "EXPENSE_AMEND_FAILED"));
        }
    }

    /** Keeps what was already there: a correction history is the point, not the latest line. */
    private static String appendNote(String existing, String line) {
        return existing == null || existing.isBlank() ? line : existing + "\n" + line;
    }

    /** Is there a figure to pay? Grand totals are held per currency, so any positive one counts. */
    private boolean hasAnythingToPay(Expense expense) {
        if (expense.getGrandTotals() == null) {
            return false;
        }
        return expense.getGrandTotals().stream()
            .anyMatch(price -> price.getTotalPrice() != null
                && price.getTotalPrice().compareTo(java.math.BigDecimal.ZERO) > 0);
    }

    /**
     * Withdrawing a bill, and bringing one back.
     *
     * Its own act rather than a status field on the form: cancelling says "we do
     * not owe this after all", which is a decision, and a bill with money already
     * paid against it is not one you can simply un-owe.
     */
    @Transactional
    public ResponseEntity<ApiResponse<?>> setCancelled(String idObfuscated, boolean cancelled) {
        try {
            Long id = idObfuscator.decodeId(idObfuscated);
            Expense expense = expenseRepository.findById(id).orElse(null);
            if (expense == null) {
                return ResponseEntity.status(404).body(
                    ApiResponse.error(404, "Expense not found", "EXPENSE_NOT_FOUND"));
            }

            if (cancelled) {
                boolean paidAnything = expense.getStatus() == ExpenseStatus.PARTIALLY_PAID
                    || expense.getStatus() == ExpenseStatus.PAID;
                if (paidAnything) {
                    return ResponseEntity.badRequest().body(
                        ApiResponse.error(400,
                            "Money has already been paid against this bill, so it cannot be "
                                + "cancelled. Remove the payments first if they were recorded in "
                                + "error, or record a refund from the vendor.",
                            "EXPENSE_ALREADY_PAID"));
                }
                expense.setStatus(ExpenseStatus.CANCELLED);
            } else {
                if (expense.getStatus() != ExpenseStatus.CANCELLED) {
                    return ResponseEntity.badRequest().body(
                        ApiResponse.error(400, "This bill is not cancelled", "EXPENSE_NOT_CANCELLED"));
                }
                // back to where it was: payments decide the rest from here
                expense.setStatus(ExpenseStatus.RECORDED);
            }

            expense = expenseRepository.save(expense);
            stateTransitionService.recomputeStatus(expense.getId());

            return ResponseEntity.ok(ApiResponse.success(200,
                cancelled ? "Bill cancelled" : "Bill reopened", null));
        } catch (Exception e) {
            log.error("Error changing expense cancellation", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                ApiResponse.error(500, "Failed to change the bill", "EXPENSE_UPDATE_FAILED"));
        }
    }
}
