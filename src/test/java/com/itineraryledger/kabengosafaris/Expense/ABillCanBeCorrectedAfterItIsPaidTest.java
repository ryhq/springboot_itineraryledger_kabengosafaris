package com.itineraryledger.kabengosafaris.Expense;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A supplier who reissues their own invoice must not leave us holding a wrong figure forever.
 *
 * <p>Spice Island issued INV-3848 at USD 1,560 for three nights, then reissued it at USD 2,080
 * when a late check-out on the last day was agreed and billed as a fourth night. We paid the
 * new figure. The bill stayed at the old one, showing a balance of minus USD 520, and there was
 * no way to correct it: line items freeze outside DRAFT, the totals are derived from those line
 * items, and PAID transitions nowhere, so every door was shut. The record was wrong and the
 * system was built to keep it that way.
 *
 * <p>Amending is the door, and it is an act with a reason rather than an unlocked field, so the
 * three things that make it safe are what this guards: it is reachable, it insists on a reason,
 * and the two consequences of a paid bill becoming a draft are handled - the status has to come
 * back from the payments, and a draft holding payments must not be deletable.
 *
 * <p>Read from the source rather than exercised through Spring, like the workflow test beside
 * it: what broke was the shape of the rules, and the rules are visible here.
 */
class ABillCanBeCorrectedAfterItIsPaidTest {

    private static final Path EXPENSE = Path.of("src/main/java/com/itineraryledger/"
        + "kabengosafaris/Expense");

    private static String read(String relative) throws IOException {
        return Files.readString(EXPENSE.resolve(relative));
    }

    @Test
    @DisplayName("a recorded bill has a door back to draft")
    void amendingIsReachable() throws IOException {
        String controller = read("Controller/ExpenseController.java");
        assertTrue(controller.contains("@PostMapping(\"/{id}/amend\")"),
            "Without this endpoint a bill whose supplier reissued the invoice is frozen at a "
                + "figure nobody ever owed, which is where EXP-000013 sat");
        assertTrue(controller.contains("reopenForCorrection("),
            "The amend endpoint must reach the service method that does the work");

        /*
         * Named, not invented: a permission the catalogue does not carry 403s for everybody,
         * SUPERADMIN included, and this is the one the other bill acts already use.
         */
        int amend = controller.indexOf("@PostMapping(\"/{id}/amend\")");
        String guarded = controller.substring(Math.max(0, amend - 200), amend + 200);
        assertTrue(guarded.contains("PERM_UPDATE_EXPENSE"),
            "Amending must sit behind the permission record, cancel and reopen already use:\n"
                + guarded);
    }

    @Test
    @DisplayName("it refuses to reopen a bill without being told why")
    void aCorrectionCarriesItsReason() throws IOException {
        String service = read("Services/ExpenseServices/ExpenseUpdateService.java");
        int method = service.indexOf("reopenForCorrection(String idObfuscated");
        assertTrue(method > 0, "reopenForCorrection is gone or renamed");
        String body = service.substring(method, service.indexOf("hasAnythingToPay(Expense", method));

        assertTrue(body.contains("EXPENSE_AMEND_REASON_REQUIRED"),
            "A settled total that changes with no reason on the record is indistinguishable "
                + "from one quietly rewritten");
        assertTrue(body.contains("EXPENSE_CANCELLED"),
            "A cancelled bill is a different question - reopen answers that one - and amending "
                + "it would resurrect it through the side door");
        assertTrue(body.contains("ExpenseStatus.DRAFT"),
            "Reopening has to actually put the bill back to DRAFT; nothing else unfreezes the "
                + "line items");
        assertTrue(service.contains("action = \"AMEND_EXPENSE\""),
            "The one write that touches an agreed figure is the one that must be audited");
    }

    @Test
    @DisplayName("recording a corrected bill again settles its status from the payments on it")
    void aCorrectedBillDoesNotReadAsUnpaid() throws IOException {
        String service = read("Services/ExpenseServices/ExpenseUpdateService.java");
        int method = service.indexOf("markRecorded(String idObfuscated");
        assertTrue(method > 0, "markRecorded is gone or renamed");
        String body = service.substring(method, service.indexOf("reopenForCorrection(", method));

        assertTrue(body.contains("stateTransitionService.recomputeStatus("),
            "A corrected bill comes back through markRecorded carrying everything already paid "
                + "against it. Leaving it at RECORDED says nobody paid, so EXP-000013 would read "
                + "as owing USD 2,080 the moment it was fixed");
    }

    @Test
    @DisplayName("a draft holding payments cannot be deleted")
    void amendingDoesNotMakeAPaidBillDeletable() throws IOException {
        String service = read("Services/ExpenseServices/ExpenseDeleteService.java");

        /*
         * DRAFT used to prove nothing had been paid, because nothing came back down to it.
         * Amending ends that, and the status check alone would now delete a paid bill and its
         * whole payment history.
         */
        assertTrue(service.contains("countByExpenseId("),
            "Delete must ask about the money, not only the status: once a paid bill can be "
                + "reopened to DRAFT, isDeletable() stops meaning 'nothing has been paid'");
        int guard = service.indexOf("countByExpenseId(");
        String around = service.substring(Math.max(0, guard - 400), Math.min(service.length(), guard + 700));
        assertTrue(around.contains("skipped.add("),
            "A refused delete has to come back as a skipped entry with a reason, never a 200 "
                + "that deleted nothing:\n" + around);
    }
}
