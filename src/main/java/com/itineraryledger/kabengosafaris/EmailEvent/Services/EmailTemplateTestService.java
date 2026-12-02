package com.itineraryledger.kabengosafaris.EmailEvent.Services;

import com.itineraryledger.kabengosafaris.EmailAccount.EmailAccountServices.EmailSendingService;
import com.itineraryledger.kabengosafaris.EmailEvent.EmailEventRepository;
import com.itineraryledger.kabengosafaris.EmailEvent.EmailTemplateRepository;
import com.itineraryledger.kabengosafaris.EmailEvent.ModalEntity.EmailEvent;
import com.itineraryledger.kabengosafaris.EmailEvent.ModalEntity.EmailTemplate;
import com.itineraryledger.kabengosafaris.Response.ApiResponse;
import com.itineraryledger.kabengosafaris.Security.IdObfuscator;
import com.itineraryledger.kabengosafaris.Security.JwtTokenProvider;
import com.itineraryledger.kabengosafaris.Security.SecuritySettings.SecuritySettingsGetterServices;
import com.itineraryledger.kabengosafaris.User.User;
import com.itineraryledger.kabengosafaris.User.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * Service for testing email templates by sending test emails to authenticated users
 *
 * This service handles:
 * - Validating the email event and template exist and are enabled
 * - Getting the authenticated user from the security context
 * - Generating appropriate test data based on the event type (each event has its own test implementation)
 * - Rendering the specified template with test variables
 * - Sending the test email to the user's email address
 *
 * IMPORTANT: Each email event type MUST have its own test implementation in the switch statement.
 * If a test is not implemented for an event, an error will be returned to the user.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EmailTemplateTestService {

    /** whoever this installation is - a test send that names the wrong company teaches nothing */
    @org.springframework.beans.factory.annotation.Value("${app.company.name:Management}")
    private String brandName;

    /** The same property the live availability letter greets with, so a test reads identically. */
    /*
     * A test send must show what a REAL send would show, so company identity comes from the profile
     * via the renderer - this class supplies sample business data only. It used to hardcode
     * info@kabengosafaris.com and fall back to "Kabengo Safaris", and because a caller's variables
     * win over the merged ones, that would have overridden another company's own details in the one
     * email they send to check their branding.
     */
    @Value("${app.brand.accent:#1c7a58}")
    private String brandAccent;

    @Value("${app.company.name:}")
    private String companyName;

    private final EmailEventRepository emailEventRepository;
    private final EmailTemplateRepository emailTemplateRepository;
    private final UserRepository userRepository;
    private final EmailTemplateService emailTemplateService;
    private final EmailSendingService emailSendingService;
    private final JwtTokenProvider jwtTokenProvider;
    private final SecuritySettingsGetterServices securitySettingsGetterServices;
    private final IdObfuscator idObfuscator;

    /** Who this installation is, for the letters that print an address. Never a literal. */
    private final com.itineraryledger.kabengosafaris.CompanyProfile.Services.CompanyIdentityService
        companyIdentityService;

    /**
     * The company pass, the same one a real send goes through.
     *
     * A test send used to substitute its sample business data and stop there, so every
     * {{companyName}} and {{companyAccent}} left the building unresolved. In the inbox that read
     * "Thank you for registering with !" over a layout with no colours at all - the accent sits
     * inside the stylesheet, and a mail client meeting `{{` in CSS discards the block rather than
     * guessing. The whole point of a test send is to show what the customer will get.
     */
    private final com.itineraryledger.kabengosafaris.CompanyProfile.Services.CompanyPlaceholderRenderer companyPlaceholderRenderer;

    @Value("${app.management.base.url}")
    private String appManagementBaseUrl;

    /**
     * Send a test email using a specific template to the authenticated user
     *
     * @param eventId The obfuscated email event ID
     * @param templateId The obfuscated template ID
     * @param authentication The authenticated user
     * @return ResponseEntity with test result
     */
    public ResponseEntity<ApiResponse<?>> sendTestEmail(String eventId, String templateId, Authentication authentication) {
        try {
            log.info("Sending test email for template ID: {} in event ID: {}", templateId, eventId);

            // 1. Decode IDs
            Long decodedEventId = idObfuscator.decodeId(eventId);
            Long decodedTemplateId = idObfuscator.decodeId(templateId);

            // 2. Get email event and validate
            EmailEvent event = emailEventRepository.findById(decodedEventId)
                .orElseThrow(() -> new IllegalArgumentException("Email event not found with ID: " + eventId));

            if (!event.getEnabled()) {
                return ResponseEntity.badRequest().body(
                    ApiResponse.error(400, "Cannot send test email - event is disabled: " + event.getName(), "EVENT_DISABLED")
                );
            }

            // 3. Get email template and validate
            EmailTemplate template = emailTemplateRepository.findById(decodedTemplateId)
                .orElseThrow(() -> new IllegalArgumentException("Email template not found with ID: " + templateId));

            // Validate template belongs to this event
            if (!template.getEmailEvent().getId().equals(decodedEventId)) {
                return ResponseEntity.badRequest().body(
                    ApiResponse.error(400, "Template does not belong to the specified event", "TEMPLATE_EVENT_MISMATCH")
                );
            }

            if (!template.getEnabled()) {
                return ResponseEntity.badRequest().body(
                    ApiResponse.error(400, "Cannot send test email - template is disabled: " + template.getName(), "TEMPLATE_DISABLED")
                );
            }

            // 4. Get authenticated user
            String username = authentication.getName();
            User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found: " + username));

            log.info("Sending test email for event '{}' using template '{}' to user: {} ({})",
                event.getName(), template.getName(), user.getUsername(), user.getEmail());

            // 5. Generate test variables and subject based on event type
            TestEmailData testData = generateTestEmailData(event.getName(), user);

            // 6. Render specific template with test variables
            String htmlContent = emailTemplateService.readTemplateFile(template.getFileName());
            htmlContent = replacePlaceholders(htmlContent, testData.variables);

            // 7. Send email
            emailSendingService.sendHtmlEmail(user.getEmail(), testData.subject, htmlContent);

            // 8. Build response
            Map<String, Object> responseData = new HashMap<>();
            responseData.put("eventName", event.getName());
            responseData.put("templateName", template.getName());
            responseData.put("recipientEmail", user.getEmail());
            responseData.put("subject", testData.subject);
            responseData.put("sentAt", LocalDateTime.now().format(DateTimeFormatter.ISO_DATE_TIME));

            log.info("Test email sent successfully for event '{}' using template '{}' to {}",
                event.getName(), template.getName(), user.getEmail());

            return ResponseEntity.ok(
                ApiResponse.success(
                    200,
                    "Test email sent successfully to " + user.getEmail(),
                    responseData
                )
            );

        } catch (UnsupportedOperationException e) {
            log.warn("Test not implemented for email event: {}", e.getMessage());
            return ResponseEntity.status(501).body(
                ApiResponse.error(501, e.getMessage(), "TEST_NOT_IMPLEMENTED")
            );
        } catch (IllegalArgumentException e) {
            log.error("Invalid request for test email: {}", e.getMessage());
            return ResponseEntity.badRequest().body(
                ApiResponse.error(400, e.getMessage(), "INVALID_REQUEST")
            );
        } catch (IllegalStateException e) {
            log.error("Configuration error for test email: {}", e.getMessage());
            return ResponseEntity.status(500).body(
                ApiResponse.error(500, "Email configuration error: " + e.getMessage(), "CONFIGURATION_ERROR")
            );
        } catch (Exception e) {
            log.error("Failed to send test email", e);
            return ResponseEntity.status(500).body(
                ApiResponse.error(500, "Failed to send test email: " + e.getMessage(), "INTERNAL_ERROR")
            );
        }
    }

    /**
     * Generate test email data (variables and subject) for a given email event type
     *
     * IMPORTANT: Each email event type MUST have its own implementation here.
     * If a test is not implemented, an UnsupportedOperationException will be thrown.
     *
     * @param eventName The email event name
     * @param user The user to send the test email to
     * @return TestEmailData containing variables and subject
     * @throws UnsupportedOperationException if test is not implemented for this event type
     */
    private TestEmailData generateTestEmailData(String eventName, User user) {
        switch (eventName) {
            case "USER_REGISTRATION":
                return generateUserRegistrationTestData(user);

            case "PASSWORD_RESET":
                return generatePasswordResetTestData(user);

            case "BACKUP_SUCCESS":
                return generateBackupSuccessTestData(user);

            case "BACKUP_FAILURE":
                return generateBackupFailureTestData(user);

            case "NEWSLETTER_SUBSCRIPTION":
                return generateNewsletterSubscriptionTestData(user);

            case "BOOKING_INQUIRY":
                return generateBookingInquiryTestData(user);

            case "CONTACT_US":
                return generateContactUsTestData(user);

            // the four that answer the public rather than the office
            case "NEWSLETTER_CONFIRM":
                return generateNewsletterConfirmTestData(user);

            case "NEWSLETTER_WELCOME":
                return generateNewsletterWelcomeTestData(user);

            case "CONTACT_US_RECEIVED":
                return generateContactUsReceivedTestData(user);

            case "BOOKING_INQUIRY_RECEIVED":
                return generateBookingInquiryReceivedTestData(user);

            case "PORTAL_ACCESS_CODE":
                return generatePortalAccessCodeTestData(user);

            case "PORTAL_NEW_DEVICE":
                return generatePortalNewDeviceTestData(user);

            case "PORTAL_INVITATION":
                return generatePortalInvitationTestData(user);

            case "PORTAL_TRIP_LINK":
                return generatePortalTripLinkTestData(user);

            case "PORTAL_PROPOSAL_SUBMITTED":
                return generatePortalProposalSubmittedTestData(user);

            case "PORTAL_QUOTE_AGREED":
                return generatePortalQuoteAgreedTestData(user);

            case "PORTAL_QUOTE_DECLINED":
                return generatePortalQuoteDeclinedTestData(user);

            case "PORTAL_PROPOSAL_IN_REVIEW":
                return generatePortalProposalInReviewTestData(user);

            case "PORTAL_PROPOSAL_RETURNED":
                return generatePortalProposalReturnedTestData(user);

            case "SEND_QUOTE":
                return generateQuoteSentTestData(user);

            case "SAFARI_PAYMENT_GAP":
                return generateSafariPaymentGapTestData(user);

            case "SAFARI_READINESS_ALERT":
                return generateSafariReadinessAlertTestData(user);

            case "BILL_DUE_REMINDER":
                return generateBillDueReminderTestData(user);

            case "SEND_INVOICE":
                return generateInvoiceSentTestData(user);

            case "SEND_CREDIT_NOTE":
                return generateCreditNoteSentTestData(user);

            case "SEND_PAYMENT_RECEIPT":
                return generatePaymentReceiptSentTestData(user);

            case "SEND_PAYMENT_ADVICE":
                return generatePaymentAdviceTestData(user);

            case "SAFARI_STARTED":
                return generateSafariStartedTestData(user);

            case "SAFARI_COMPLETED":
                return generateSafariCompletedTestData(user);

            case "SAFARI_POST_TRIP_REMINDER":
                return generateSafariPostTripReminderTestData(user);

            case "AVAILABILITY_REQUEST":
                return generateAvailabilityRequestTestData(user);

            case "AVAILABILITY_REQUEST_CHASE":
                return generateAvailabilityChaseTestData(user);

            case "SEAT_REQUEST":
                return generateSeatRequestTestData(user);

            case "SEAT_REQUEST_CHASE":
                return generateSeatRequestChaseTestData(user);

            case "SEND_SAFARI_DETAILS":
                return generateSafariDetailsTestData(user);

            case "SEND_SAFARI_MESSAGE":
                return generateSafariCustomerMessageTestData(user);

            default:
                throw new UnsupportedOperationException(
                    "Test email not implemented for event: " + eventName + ". " +
                    "Please implement a test case in EmailTemplateTestService.generateTestEmailData()"
                );
        }
    }

    /**
     * Generate test data for USER_REGISTRATION email event
     *
     * @param user The user to send the test email to
     * @return TestEmailData with registration-specific variables and subject
     */
    private TestEmailData generateUserRegistrationTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        // Generate test activation token
        String activationToken = jwtTokenProvider.generateRegistrationTokenFromUsername(user.getUsername());
        String activationLink = appManagementBaseUrl + "/account-activation?token=" + activationToken;

        // Calculate expiration time
        Long expirationMinutes = securitySettingsGetterServices.getRegistrationJwtExpirationMinutes();
        LocalDateTime expirationDateTime = LocalDateTime.now().plusMinutes(expirationMinutes);
        Long expirationHours = expirationMinutes / 60;

        // Populate variables
        variables.put("username", user.getUsername());
        variables.put("email", user.getEmail());
        variables.put("firstName", user.getFirstName());
        variables.put("lastName", user.getLastName());
        variables.put("phoneNumber", user.getPhoneNumber() != null ? user.getPhoneNumber() : "");
        variables.put("enabled", String.valueOf(user.getEnabled()));
        variables.put("accountLocked", String.valueOf(user.getAccountLocked()));
        variables.put("createdAt", user.getCreatedAt().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        variables.put("activationToken", activationToken);
        variables.put("activationLink", activationLink);
        variables.put("expirationHours", String.valueOf(expirationHours));
        variables.put("expirationDateTime", expirationDateTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

        String subject = "[TEST] Welcome to " + brandName + " - Activate Your Account";

        return new TestEmailData(variables, subject);
    }

    /**
     * Generate test data for PASSWORD_RESET email event
     *
     * @param user The user to send the test email to
     * @return TestEmailData with password reset-specific variables and subject
     */
    private TestEmailData generatePasswordResetTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        // Generate test password reset token
        String resetToken = jwtTokenProvider.generatePasswordResetTokenFromUsername(user.getUsername());
        String resetLink = appManagementBaseUrl + "/reset-password?token=" + resetToken;

        // Calculate expiration time
        Long expirationMinutes = securitySettingsGetterServices.getPasswordResetJwtExpirationMinutes();
        LocalDateTime expirationDateTime = LocalDateTime.now().plusMinutes(expirationMinutes);
        LocalDateTime requestedAt = LocalDateTime.now();

        // Populate variables
        variables.put("username", user.getUsername());
        variables.put("email", user.getEmail());
        variables.put("firstName", user.getFirstName() != null ? user.getFirstName() : "");
        variables.put("lastName", user.getLastName() != null ? user.getLastName() : "");
        variables.put("resetToken", resetToken);
        variables.put("resetLink", resetLink);
        variables.put("expirationMinutes", String.valueOf(expirationMinutes));
        variables.put("expirationDateTime", expirationDateTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        variables.put("requestedAt", requestedAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

        String subject = "[TEST] Password Reset Request - " + brandName;

        return new TestEmailData(variables, subject);
    }

    /**
     * Generate test data for BACKUP_SUCCESS email event
     *
     * @param user The user to send the test email to
     * @return TestEmailData with backup success-specific variables and subject
     */
    /**
     * Sample data for the bill due reminder.
     *
     * Written as the three-days-out warning rather than the seven-day one, because that is the
     * variant with something to prove: it is the middle of the three, so seeing it renders correctly
     * says the urgency line, the amount and the optional blocks all behave. A test of the earliest
     * warning would look identical and demonstrate less.
     *
     * Both optional blocks are filled - the vendor's own reference and the trip - since a test that
     * leaves them empty shows a letter with two sections silently missing and no way to tell whether
     * that was the data or the template.
     */
    /*
     * The three customer-facing money letters. They had no test case either, so "Send me a test"
     * refused on all three exactly as it did on the reminder - found while fixing that one, and
     * fixed here rather than left to be discovered one template at a time.
     *
     * Every OPTIONAL field is filled on purpose. A test that leaves them blank renders a letter with
     * whole sections quietly missing, and gives no way to tell whether the template is wrong or the
     * sample simply had nothing to put there.
     */
    private TestEmailData generateInvoiceSentTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDate today = LocalDate.now();

        variables.put("customerName", displayName(user));
        variables.put("invoiceCode", "INV-000000");
        variables.put("invoiceTitle", "Sample Safari - Northern Circuit");
        variables.put("issueDate", today.toString());
        variables.put("dueDate", today.plusDays(14).toString());
        variables.put("grandTotal", "USD 4,850.00");
        variables.put("safariName", "Sample Safari - Northern Circuit");
        variables.put("safariCode", "SAF-0D0N-00000");
        variables.put("itemsSummary", "Accommodation, park fees and activities for 2 guests");
        variables.put("paymentTerms", "50% deposit on confirmation, balance 30 days before arrival");
        variables.put("customerNotes", "Sample note - this invoice is a test and is not payable.");
        variables.put("sentDate", today.toString());
        variables.put("companyEmail", companyEmail());

        return new TestEmailData(variables, "[TEST] Invoice INV-000000 | USD 4,850.00");
    }

    private TestEmailData generateCreditNoteSentTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDate today = LocalDate.now();

        variables.put("customerName", displayName(user));
        variables.put("creditNoteCode", "CRN-000000");
        variables.put("creditNoteTitle", "Sample credit - one night not taken");
        variables.put("issueDate", today.toString());
        variables.put("invoiceCode", "INV-000000");
        variables.put("totalCredit", "USD 420.00");
        variables.put("reason", "A night released before arrival at the guests' request");
        variables.put("itemsSummary", "1 x Double Room, Full Board - 1 night");
        variables.put("customerNotes", "Sample note - this credit note is a test.");
        variables.put("sentDate", today.toString());
        variables.put("companyEmail", companyEmail());

        return new TestEmailData(variables, "[TEST] Credit note CRN-000000 | USD 420.00");
    }

    private TestEmailData generatePaymentReceiptSentTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDate today = LocalDate.now();

        variables.put("customerName", displayName(user));
        variables.put("invoiceCode", "INV-000000");
        variables.put("invoiceTitle", "Sample Safari - Northern Circuit");
        variables.put("paymentAmount", "USD 2,425.00");
        variables.put("paymentDate", today.toString());
        variables.put("paymentMethod", "Bank transfer");
        variables.put("paymentReference", "TRF-SAMPLE-0001");
        variables.put("grandTotal", "USD 4,850.00");
        variables.put("totalPaid", "USD 2,425.00");
        variables.put("balanceRemaining", "USD 2,425.00");
        variables.put("paymentStatus", "Part paid");
        variables.put("safariName", "Sample Safari - Northern Circuit");
        variables.put("safariCode", "SAF-0D0N-00000");
        variables.put("paymentNotes", "Sample note - this receipt is a test.");
        /*
         * The cross-currency block filled too: it is the part of this letter most likely to be got
         * wrong, and a test that never exercises it is a test that never checks it.
         */
        variables.put("isCrossCurrency", "true");
        variables.put("exchangeRate", "2,600.00");
        variables.put("invoiceCurrency", "USD");
        variables.put("paymentCurrency", "TZS");
        variables.put("equivalentAmount", "TZS 6,305,000.00");
        variables.put("bankAccountName", "Sample operating account");
        variables.put("sentDate", today.toString());
        variables.put("companyEmail", companyEmail());

        return new TestEmailData(variables, "[TEST] Payment received | INV-000000 | USD 2,425.00");
    }

    /** The signed-in person, since a test letter is addressed to whoever asked for it. */
    private String displayName(User user) {
        String full = ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
            + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return full.isEmpty() ? user.getUsername() : full;
    }

    /** Never a literal: whose installation this is comes from the company record. */
    private String companyEmail() {
        return companyIdentityService.snapshot().email();
    }

    /**
     * A part payment on purpose.
     *
     * Sending the settled case as the sample would hide the line that matters most: a supplier
     * reading "still owing 0.00" when 620 is outstanding stops chasing a balance they are owed.
     */
    private TestEmailData generatePaymentAdviceTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        variables.put("vendorName", "Sample Lodge Ltd");
        variables.put("settlement", "Part payment");
        variables.put("amountPaid", "USD 620.00");
        variables.put("paidOn", LocalDate.now().toString());
        variables.put("method", "Bank transfer");
        variables.put("reference", "FT26090712345");
        variables.put("paidFrom", "Sample operating account");
        variables.put("billCode", "EXP-000000");
        variables.put("billTitle", "Sample Lodge - Double Room, Full Board - 2 rooms - day 4");
        variables.put("billDescription", "Two nights, half board, arriving 10 September");
        variables.put("vendorReference", "INV-SAMPLE-0001");
        variables.put("billTotal", "USD 1,240.00");
        variables.put("balanceRemaining", "USD 620.00");
        variables.put("isSettled", "no");
        variables.put("safariName", "Sample Safari - Northern Circuit");
        variables.put("safariCode", "SAF-0D0N-00000");
        variables.put("notes", "Balance to follow once the second room is confirmed.");

        String subject = "[TEST] Payment sent | " + variables.get("amountPaid")
                + " | " + variables.get("billCode");

        return new TestEmailData(variables, subject);
    }

    private TestEmailData generateBillDueReminderTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        LocalDate dueDate = LocalDate.now().plusDays(3);

        variables.put("urgency", "Due in 3 days");
        variables.put("daysAway", "3");
        variables.put("billCode", "EXP-000000");
        variables.put("billTitle", "Sample Lodge - Double Room, Full Board - 2 rooms - day 4");
        variables.put("vendorName", "Sample Lodge Ltd");
        variables.put("amount", "USD 1,240.00");
        variables.put("dueDate", dueDate.toString());
        variables.put("reference", "INV-SAMPLE-0001");
        variables.put("status", "DRAFT");
        variables.put("safariName", "Sample Safari - Northern Circuit");
        variables.put("safariCode", "SAF-0D0N-00000");

        String subject = "[TEST] Due in 3 days | " + variables.get("vendorName")
                + " | " + variables.get("amount");

        return new TestEmailData(variables, subject);
    }

    private TestEmailData generateBackupSuccessTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        // Generate realistic test backup data
        LocalDateTime backupTime = LocalDateTime.now();
        LocalDateTime nextBackupTime = LocalDateTime.now().plusDays(1);
        String testBackupFilename = "backup_" +
            backupTime.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".zip";

        // Populate variables
        variables.put("backupTime", backupTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        variables.put("backupType", "FULL");
        variables.put("backupSize", "2.8 MB");
        variables.put("databaseIncluded", "Yes");
        variables.put("filesIncluded", "Yes");
        variables.put("compressionFormat", "zip");
        variables.put("compressionLevel", "6");
        variables.put("backupPath", "/srv/backups/" + testBackupFilename);
        variables.put("backupDownloadLink", appManagementBaseUrl + "/api/backups/download/" + testBackupFilename);
        variables.put("retentionDays", "30");
        variables.put("nextBackupTime", nextBackupTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

        String subject = "[TEST] Backup Completed Successfully - " + brandName;

        return new TestEmailData(variables, subject);
    }

    /**
     * Generate test data for BACKUP_FAILURE email event
     *
     * @param user The user to send the test email to
     * @return TestEmailData with backup failure-specific variables and subject
     */
    private TestEmailData generateBackupFailureTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        // Generate realistic test failure data
        LocalDateTime failureTime = LocalDateTime.now();
        LocalDateTime lastSuccessfulBackup = LocalDateTime.now().minusDays(1);
        LocalDateTime nextBackupTime = LocalDateTime.now().plusHours(6);

        // Populate variables
        variables.put("failureTime", failureTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        variables.put("backupType", "FULL");
        variables.put("lastSuccessfulBackup", lastSuccessfulBackup.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        variables.put("attemptNumber", "1");
        variables.put("errorMessage", "Database backup failed: Connection timeout after 30 seconds. Please check database server connectivity.");
        variables.put("nextBackupTime", nextBackupTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

        String subject = "[TEST] Backup FAILED - " + brandName;

        return new TestEmailData(variables, subject);
    }

    private TestEmailData generateNewsletterSubscriptionTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        variables.put("subscriberEmail", user.getEmail());
        variables.put("subscriberName", user.getFirstName() + " " + user.getLastName());
        variables.put("subscriptionDate", LocalDateTime.now().format(
                DateTimeFormatter.ofPattern("MMMM dd, yyyy 'at' hh:mm a")));
        variables.put("preferredLocale", "en");
        variables.put("source", "WEBSITE");
        variables.put("isResubscription", "false");
        variables.put("linkedCustomerName", user.getFirstName() + " " + user.getLastName());
        variables.put("totalActiveSubscribers", "142");

        String subject = "[TEST] New Newsletter Subscription: " + user.getEmail();

        return new TestEmailData(variables, subject);
    }

    private TestEmailData generateBookingInquiryTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("MMMM dd, yyyy");

        variables.put("inquiryCode", "INQ-0001-" + String.format("%02d-%02d", now.getMonthValue(), now.getYear() % 100));
        variables.put("firstName", user.getFirstName() != null ? user.getFirstName() : "John");
        variables.put("lastName", user.getLastName() != null ? user.getLastName() : "Doe");
        variables.put("email", user.getEmail());
        variables.put("phone", "+255 700 123 456");
        variables.put("country", "United States");
        variables.put("adults", "2");
        variables.put("children", "1");
        variables.put("totalTravelers", "3");
        variables.put("preferredStartDate", now.plusMonths(2).format(dateFormatter));
        variables.put("preferredEndDate", now.plusMonths(2).plusDays(7).format(dateFormatter));
        variables.put("budgetCategory", "MID_RANGE");
        variables.put("tripType", "WILDLIFE_SAFARI");
        variables.put("specialRequests", "We would love to see the Great Migration if possible. Vegetarian meals preferred.");
        variables.put("message", "Hi, we're planning a family safari trip to Tanzania and would love to get more details about your packages.");
        variables.put("source", "WEBSITE");
        variables.put("preferredLocale", "en");
        variables.put("inquiryDate", now.format(DateTimeFormatter.ofPattern("MMMM dd, yyyy 'at' hh:mm a")));
        variables.put("itineraryName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("itineraryCode", "SAF-001");
        variables.put("itineraryTotalDays", "7");
        variables.put("itineraryTotalNights", "6");
        variables.put("itineraryStartLocation", "Arusha");
        variables.put("itineraryEndLocation", "Arusha");
        variables.put("itineraryDescription", "Experience the best of Northern Tanzania with visits to Serengeti, Ngorongoro Crater, and Lake Manyara.");

        String subject = "[TEST] New Booking Inquiry: " + variables.get("inquiryCode") + " - " + variables.get("firstName") + " " + variables.get("lastName");

        return new TestEmailData(variables, subject);
    }

    private TestEmailData generateContactUsTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        LocalDateTime now = LocalDateTime.now();

        variables.put("contactCode", "MSG-0001-" + String.format("%02d-%02d", now.getMonthValue(), now.getYear() % 100));
        variables.put("name", user.getFirstName() + " " + user.getLastName());
        variables.put("email", user.getEmail());
        variables.put("phone", "+255 700 987 654");
        variables.put("subject", "Safari Package Inquiry");
        variables.put("message", "Hello, I would like to know more about your 5-day Serengeti safari package. Could you please send me the detailed itinerary and pricing? We are a group of 4 adults planning to visit in August.");
        variables.put("source", "WEBSITE");
        variables.put("preferredLocale", "en");
        variables.put("contactDate", now.format(DateTimeFormatter.ofPattern("MMMM dd, yyyy 'at' hh:mm a")));

        String subject = "[TEST] New Contact Message: " + variables.get("contactCode") + " - " + variables.get("subject");

        return new TestEmailData(variables, subject);
    }

    /**
     * Sample data for the four acknowledgements the public receives.
     *
     * <p>The links point at example.test rather than at us: a test send goes to whoever pressed
     * the button, and a working confirmation link in a test email would subscribe a colleague or,
     * worse, retire a real token.
     */
    private TestEmailData generateNewsletterConfirmTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("email", user.getEmail());
        variables.put("name", user.getFirstName() + " " + user.getLastName());
        variables.put("greetingName", user.getFirstName());
        variables.put("confirmUrl", "https://example.test/confirm?token=sample");
        variables.put("unsubscribeUrl", "https://example.test/unsubscribe?token=sample");
        variables.put("preferredLocale", "en");
        variables.put("source", "WEBSITE");
        variables.put("subscribedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy")));
        variables.put("expiresInDays", "14");
        return new TestEmailData(variables, "[TEST] Please confirm your subscription");
    }

    private TestEmailData generateNewsletterWelcomeTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("email", user.getEmail());
        variables.put("name", user.getFirstName() + " " + user.getLastName());
        variables.put("greetingName", user.getFirstName());
        variables.put("confirmedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy")));
        variables.put("preferredLocale", "en");
        variables.put("unsubscribeUrl", "https://example.test/unsubscribe?token=sample");
        variables.put("websiteUrl", "https://example.test");
        return new TestEmailData(variables, "[TEST] Welcome to our safari news");
    }

    private TestEmailData generateContactUsReceivedTestData(User user) {
        LocalDateTime now = LocalDateTime.now();
        Map<String, String> variables = new HashMap<>();
        String code = "MSG-0001-" + String.format("%02d-%02d", now.getMonthValue(), now.getYear() % 100);
        variables.put("contactCode", code);
        variables.put("name", user.getFirstName() + " " + user.getLastName());
        variables.put("greetingName", user.getFirstName());
        variables.put("email", user.getEmail());
        variables.put("phone", "+255 700 987 654");
        variables.put("subject", "A quick question about August");
        variables.put("message", "Hello, we are four adults hoping to see the migration in August. "
            + "Could you tell us which camps you would recommend, and roughly what a week costs?");
        variables.put("messageExcerpt", "Hello, we are four adults hoping to see the migration in August.");
        variables.put("contactDate", now.format(DateTimeFormatter.ofPattern("d MMMM yyyy 'at' HH:mm")));
        variables.put("replyWithinHours", "24");
        variables.put("source", "WEBSITE");
        variables.put("preferredLocale", "en");
        return new TestEmailData(variables, "[TEST] We have your message (" + code + ")");
    }

    private TestEmailData generateBookingInquiryReceivedTestData(User user) {
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter readable = DateTimeFormatter.ofPattern("d MMMM yyyy");
        Map<String, String> variables = new HashMap<>();
        String code = "INQ-0001-" + String.format("%02d-%02d", now.getMonthValue(), now.getYear() % 100);
        variables.put("inquiryCode", code);
        variables.put("firstName", user.getFirstName());
        variables.put("lastName", user.getLastName());
        variables.put("greetingName", user.getFirstName());
        variables.put("email", user.getEmail());
        variables.put("phone", "+255 700 987 654");
        variables.put("country", "United Kingdom");
        variables.put("adults", "2");
        variables.put("children", "1");
        variables.put("totalTravelers", "3");
        variables.put("travellersSummary", "2 adults and 1 child");
        variables.put("preferredStartDate", now.plusMonths(6).format(readable));
        variables.put("preferredEndDate", now.plusMonths(6).plusDays(9).format(readable));
        variables.put("preferredDatesSummary",
            now.plusMonths(6).format(readable) + " to " + now.plusMonths(6).plusDays(9).format(readable));
        variables.put("preferredDurationDays", "10");
        variables.put("budgetCategory", "MID_RANGE");
        variables.put("budgetCategoryLabel", "Mid range");
        variables.put("tripType", "PRIVATE");
        variables.put("tripTypeLabel", "Private");
        variables.put("interests", "Wildlife, Photography");
        variables.put("destinations", "Serengeti National Park, Ngorongoro Conservation Area");
        variables.put("specialRequests", "One of us is vegetarian.");
        variables.put("message", "We would like to see the crater and spend a few days on the coast afterwards.");
        variables.put("source", "WEBSITE");
        variables.put("preferredLocale", "en");
        variables.put("inquiryDate", now.format(DateTimeFormatter.ofPattern("d MMMM yyyy 'at' HH:mm")));
        variables.put("replyWithinHours", "24");
        variables.put("itineraryName", "10 Days Northern Circuit and Zanzibar");
        variables.put("itineraryCode", "ITI-10D9N-0000");
        variables.put("itineraryUrl", "https://example.test/safaris/ITI-10D9N-0000");
        variables.put("itineraryTotalDays", "10");
        variables.put("itineraryTotalNights", "9");
        variables.put("itineraryStartLocation", "Kilimanjaro");
        variables.put("itineraryEndLocation", "Zanzibar");
        variables.put("itineraryDescription", "Six nights on safari and three on the coast.");
        variables.put("whatsappUrl", "https://wa.me/255700987654");
        return new TestEmailData(variables, "[TEST] We have your safari enquiry (" + code + ")");
    }

    /**
     * The access code, with a code that is obviously a sample.
     *
     * <p>000000 rather than six plausible digits: a test email that looks exactly like a real one
     * is a test email somebody eventually tries to use, and then reports as broken.
     */
    private TestEmailData generatePortalAccessCodeTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("recipientName", user.getFirstName());
        variables.put("accessCode", "000000");
        variables.put("expiryMinutes", "15");
        variables.put("tripName", "8 Days Northern Circuit");
        variables.put("portalUrl", "https://example.test/portal/sample");
        return new TestEmailData(variables, "[TEST] Your access code");
    }

    private TestEmailData generatePortalNewDeviceTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("recipientName", user.getFirstName());
        variables.put("deviceLabel", "Chrome on Windows");
        variables.put("ipAddress", "203.0.113.42");
        variables.put("openedAt", LocalDateTime.now()
            .format(DateTimeFormatter.ofPattern("d MMMM yyyy 'at' HH:mm")));
        variables.put("tripName", "8 Days Northern Circuit");
        variables.put("portalUrl", "https://example.test/portal/sample");
        return new TestEmailData(variables, "[TEST] Your trip was opened on a new device");
    }

    private TestEmailData generatePortalTripLinkTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("recipientName", user.getFirstName());
        variables.put("tripName", "8 Days Northern Circuit");
        variables.put("quoteCode", "QT-1047-1026-1");
        variables.put("portalUrl", "https://example.test/portal/sample");
        /* the optional line, filled here so the preview shows where a typed note lands */
        variables.put("message", "Lovely to speak just now. Everything we discussed is on the page.");
        return new TestEmailData(variables, "[TEST] Your trip is ready to view");
    }

    /*
     * Sample data for an invitation. The recipient is NOT the person pressing the test button:
     * this message goes to somebody the lead has named, so the preview uses a different name
     * from the inviter or it reads as though they invited themselves.
     */
    private TestEmailData generatePortalInvitationTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("recipientName", "Alex");
        variables.put("inviterName", user.getFirstName());
        variables.put("tripName", "8 Days Northern Circuit");
        variables.put("portalUrl", "https://example.test/portal/sample");
        return new TestEmailData(variables, "[TEST] You have been added to a trip");
    }

    /*
     * Sample data for the five review-loop events.
     *
     * The change summary is deliberately a realistic one rather than a single line. The whole
     * reason these emails lead with what moved is that a list of four sentences reads very
     * differently from one, and a preview that shows one tells nobody whether the layout holds.
     */
    private static final String SAMPLE_CHANGES = String.join("\n",
        "Day 3: Kudu Lodge became Farm of Dreams Lodge",
        "Day 3: Farm of Dreams Lodge, board Half Board became Full Board",
        "Day 7: Hot air balloon added",
        "Non-Resident, Child: 1 added",
        "Total: USD 18,313.40 became USD 19,450.00");

    private static final DateTimeFormatter SAMPLE_WHEN =
        DateTimeFormatter.ofPattern("d MMMM yyyy 'at' HH:mm");

    private TestEmailData generatePortalProposalSubmittedTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("tripName", "8 Days Northern Circuit");
        variables.put("quoteCode", "QT-1042-0926-1");
        variables.put("quoteTotal", "USD 19,450.00");
        variables.put("changeSummary", SAMPLE_CHANGES);
        variables.put("submittedAt", LocalDateTime.now().format(SAMPLE_WHEN));
        variables.put("panelUrl", "https://example.test/quotes");
        return new TestEmailData(variables, "[TEST] Proposal waiting: a customer");
    }

    private TestEmailData generatePortalQuoteAgreedTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("tripName", "8 Days Northern Circuit");
        variables.put("quoteCode", "QT-1042-0926-1");
        variables.put("quoteTotal", "USD 19,450.00");
        variables.put("agreedAt", LocalDateTime.now().format(SAMPLE_WHEN));
        variables.put("panelUrl", "https://example.test/quotes");
        return new TestEmailData(variables, "[TEST] Accepted: a customer");
    }

    private TestEmailData generatePortalQuoteDeclinedTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("tripName", "8 Days Northern Circuit");
        variables.put("quoteCode", "QT-1042-0926-1");
        variables.put("declineReason", "The dates no longer work for us. We may look at next June.");
        variables.put("declinedAt", LocalDateTime.now().format(SAMPLE_WHEN));
        variables.put("panelUrl", "https://example.test/quotes");
        return new TestEmailData(variables, "[TEST] Declined: a customer");
    }

    private TestEmailData generatePortalProposalInReviewTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("recipientName", user.getFirstName());
        variables.put("tripName", "8 Days Northern Circuit");
        variables.put("consultantName", user.getFirstName() + " has");
        variables.put("portalUrl", "https://example.test/portal/sample");
        return new TestEmailData(variables, "[TEST] We are working on your proposal");
    }

    private TestEmailData generatePortalProposalReturnedTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        variables.put("recipientName", user.getFirstName());
        variables.put("tripName", "8 Days Northern Circuit");
        variables.put("quoteTotal", "USD 19,450.00");
        variables.put("changeSummary", SAMPLE_CHANGES);
        variables.put("portalUrl", "https://example.test/portal/sample");
        return new TestEmailData(variables, "[TEST] Your proposal is back with you");
    }

    private TestEmailData generateQuoteSentTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("MMMM dd, yyyy");

        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("quoteCode", "QT-1042-" + String.format("%02d%02d", now.getMonthValue(), now.getYear() % 100) + "-1");
        variables.put("quoteTitle", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("sentDate", now.format(dateFormatter));
        variables.put("safariStartDate", now.plusMonths(2).format(dateFormatter));
        variables.put("itineraryName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("itineraryCode", "ITI-7D6N-1007");
        variables.put("tripType", "Private Safari");
        variables.put("totalDays", "7");
        variables.put("totalNights", "6");
        variables.put("startLocation", "Arusha");
        variables.put("endLocation", "Arusha");
        variables.put("grandTotal", "USD 3,500.00");
        variables.put("itemsSummary",
            "<div class=\"details-box\">" +
            "<h3>Cost Breakdown</h3>" +
            "<div class=\"detail-row\"><span class=\"detail-label\">Accommodation (6 nights)</span><span class=\"detail-value\">USD 1,800.00</span></div>" +
            "<div class=\"detail-row\"><span class=\"detail-label\">Park Entry Fees</span><span class=\"detail-value\">USD 1,200.00</span></div>" +
            "<div class=\"detail-row\"><span class=\"detail-label\">Activities (Game Drives)</span><span class=\"detail-value\">USD 500.00</span></div>" +
            "</div>");
        variables.put("validFrom", now.format(dateFormatter));
        variables.put("validTo", now.plusDays(30).format(dateFormatter));
        variables.put("depositPercentage", "30%");
        variables.put("depositDueDate", now.plusDays(7).format(dateFormatter));
        variables.put("fullPaymentDueDate", now.plusDays(45).format(dateFormatter));
        /* filled in the preview so somebody can see the block the real email will carry; the
         * real one is empty when the portal is off, and the template then prints nothing */
        variables.put("portalUrl", "https://example.test/portal/sample");
        variables.put("customerNotes", "Package includes all park entry fees, accommodation, meals, and ground transport. International flights not included.");

        String subject = "[TEST] Your Safari Quote: " + variables.get("quoteCode") + " - " + variables.get("quoteTitle");

        return new TestEmailData(variables, subject);
    }

    /**
     * Replace {{variableName}} placeholders with actual values
     */
    private TestEmailData generateSafariPaymentGapTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("MMMM dd, yyyy");

        variables.put("safariCode", "SAF-7D6N-1007");
        variables.put("safariName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("startDate", now.minusDays(2).format(dateFormatter));
        variables.put("endDate", now.plusDays(5).format(dateFormatter));
        variables.put("currentState", "Pending Payment");
        variables.put("daysOverdue", "2");
        variables.put("totalDays", "7");
        variables.put("alertDate", now.format(dateFormatter));

        return new TestEmailData(variables, "[TEST] CRITICAL: Payment Gap - SAF-7D6N-1007 - 7-Day Serengeti & Ngorongoro Safari");
    }

    private TestEmailData generateSafariReadinessAlertTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("MMMM dd, yyyy");

        variables.put("safariCode", "SAF-7D6N-1007");
        variables.put("safariName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("startDate", now.plusDays(5).format(dateFormatter));
        variables.put("daysUntilStart", "5");
        variables.put("phase", "Starting Soon");
        variables.put("issueCount", "3");
        variables.put("issuesList",
            "<li style=\"margin: 4px 0;\">No vehicles assigned</li>" +
            "<li style=\"margin: 4px 0;\">2 overnight day(s) missing accommodation</li>" +
            "<li style=\"margin: 4px 0;\">No passenger categories defined</li>");
        variables.put("alertDate", now.format(dateFormatter));

        return new TestEmailData(variables, "[TEST] Safari Readiness Issues - SAF-7D6N-1007 starts in 5 day(s)");
    }

    private TestEmailData generateSafariStartedTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("MMMM dd, yyyy");

        variables.put("safariCode", "SAF-7D6N-1007");
        variables.put("safariName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("startDate", now.format(dateFormatter));
        variables.put("endDate", now.plusDays(6).format(dateFormatter));
        variables.put("totalDays", "7");
        variables.put("totalNights", "6");
        variables.put("startLocation", "Arusha");
        variables.put("alertDate", now.format(dateFormatter));

        return new TestEmailData(variables, "[TEST] Safari Started: SAF-7D6N-1007 - 7-Day Serengeti & Ngorongoro Safari");
    }

    private TestEmailData generateSafariCompletedTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("MMMM dd, yyyy");

        variables.put("safariCode", "SAF-7D6N-1007");
        variables.put("safariName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("startDate", now.minusDays(7).format(dateFormatter));
        variables.put("endDate", now.minusDays(1).format(dateFormatter));
        variables.put("totalDays", "7");
        variables.put("alertDate", now.format(dateFormatter));

        return new TestEmailData(variables, "[TEST] Safari Completed: SAF-7D6N-1007 - 7-Day Serengeti & Ngorongoro Safari");
    }

    private TestEmailData generateSafariPostTripReminderTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("MMMM dd, yyyy");

        variables.put("safariCode", "SAF-7D6N-1007");
        variables.put("safariName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("endDate", now.minusDays(3).format(dateFormatter));
        variables.put("daysSinceEnd", "3");
        variables.put("pendingTasks",
            "<li style=\"margin: 4px 0;\">Collect guest feedback and reviews</li>" +
            "<li style=\"margin: 4px 0;\">Reconcile expenses and receipts</li>" +
            "<li style=\"margin: 4px 0;\">Update driver/guide logs</li>" +
            "<li style=\"margin: 4px 0;\">Close out any open invoices</li>" +
            "<li style=\"margin: 4px 0;\">File park entry receipts</li>");
        variables.put("alertDate", now.format(dateFormatter));

        return new TestEmailData(variables, "[TEST] Post-Trip Tasks Pending - SAF-7D6N-1007 - ended 3 day(s) ago");
    }

    /**
     * Sample values for the availability request - a real-shaped ask, not lorem.
     *
     * The point of a test send is to see what a lodge will see, so the sample has the two things
     * that make this letter awkward: several room types on one booking, and a meal plan that
     * CHANGES mid-stay. A test with one room and one board would look perfect while hiding both.
     *
     * roomConfiguration and mealPlan arrive as HTML list items, exactly as the live path supplies
     * them, so the test exercises the same markup rather than a simplified version of it.
     */
    private TestEmailData generateAvailabilityRequestTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        LocalDate checkIn = LocalDate.now().plusMonths(5).withDayOfMonth(29);
        LocalDate checkOut = checkIn.plusDays(3);
        DateTimeFormatter slash = DateTimeFormatter.ofPattern("dd/MM/yyyy");
        DateTimeFormatter shortDate = DateTimeFormatter.ofPattern("d MMM yyyy");

        String accent = brandAccent;

        variables.put("greetingName", "Reservations Team");

        variables.put("accommodationName", "Tukaone Weavers Camp");
        variables.put("checkIn", checkIn.format(slash));
        variables.put("checkOut", checkOut.format(slash));
        variables.put("nights", "3");
        variables.put("guestCount", "5 Guests");
        variables.put("paxBreakdown", "4 non-resident adults, 1 non-resident child");
        variables.put("roomConfiguration",
            "<li style=\"margin: 2px 0\"><strong style=\"color: #111827\">2 &times;</strong> Double Room"
            + " <span style=\"color: #6b7280\">&middot; Standard Tent</span></li>"
            + "<li style=\"margin: 2px 0\"><strong style=\"color: #111827\">1 &times;</strong> Triple Room"
            + " <span style=\"color: #6b7280\">&middot; Standard Tent</span></li>");
        variables.put("mealPlan",
            night(checkIn, slash, "Half Board")
            + night(checkIn.plusDays(1), slash, "Full Board")
            + night(checkIn.plusDays(2), slash, "Full Board"));
        /* one visit in the sample, as in the live letter: a second visit is a second request */
        variables.put("stayBlocks", "");
        variables.put("reference", "SAF-14D13N-01003 | Ultimate Northern Tanzania, Culture & Zanzibar Beach");
        variables.put("accentColor", accent);

        String subject = "[TEST] Availability Request | " + variables.get("accommodationName")
            + " | " + checkIn.getDayOfMonth() + "-" + checkOut.format(shortDate);

        return new TestEmailData(variables, subject);
    }

    /**
     * Sample values for the seat request - a return trip, which is the awkward shape.
     *
     * Two sectors a week apart rather than one, because that is where this letter can go wrong: a
     * carrier reading one date and quoting one way is the mistake worth seeing in a test send. The
     * sectors arrive as the same HTML list the live path builds.
     */
    private TestEmailData generateSeatRequestTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        LocalDate out = LocalDate.now().plusMonths(5).withDayOfMonth(8);
        LocalDate back = out.plusDays(5);
        DateTimeFormatter slash = DateTimeFormatter.ofPattern("dd/MM/yyyy");

        variables.put("greetingName", "Reservations Team");
        variables.put("airlineName", "Rift Valley Air");
        variables.put("firstDeparture", out.format(slash));
        variables.put("lastDeparture", back.format(slash));
        variables.put("sectorCount", "2");
        variables.put("seatCount", "2 Seats");
        variables.put("paxBreakdown", "2 non-resident adults");
        variables.put("sectors",
            sector(out, slash, "Arusha (ARS) to Zanzibar (ZNZ)", "14:00", 2)
            + sector(back, slash, "Zanzibar (ZNZ) to Arusha (ARS)", "departure to be advised", 2));
        variables.put("reference", "SAF-5D5N-01003 | 5 Days Zanzibar");
        variables.put("accentColor", brandAccent);

        return new TestEmailData(variables,
            "[TEST] Seat Request | " + variables.get("airlineName") + " | 2 sectors from "
                + out.format(slash));
    }

    /**
     * Sample values for the seat chase - a carrier silent for four days with a departure coming.
     *
     * Four days matters more here than it does for a lodge: a fare held without ticketing lapses,
     * so the wording has to read as urgent without reading as rude, and that can only be judged
     * against a wait.
     */
    private TestEmailData generateSeatRequestChaseTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        LocalDate askedOn = LocalDate.now().minusDays(4);
        LocalDate out = LocalDate.now().plusMonths(5).withDayOfMonth(8);
        LocalDate back = out.plusDays(5);
        DateTimeFormatter slash = DateTimeFormatter.ofPattern("dd/MM/yyyy");

        variables.put("greetingName", "Reservations Team");
        variables.put("airlineName", "Rift Valley Air");
        variables.put("askedOn", askedOn.format(slash));
        variables.put("waitingDays", "4 days");
        variables.put("firstDeparture", out.format(slash));
        variables.put("sectorCount", "2");
        variables.put("seatCount", "2 Seats");
        variables.put("sectors",
            sector(out, slash, "Arusha (ARS) to Zanzibar (ZNZ)", "14:00", 2)
            + sector(back, slash, "Zanzibar (ZNZ) to Arusha (ARS)", "departure to be advised", 2));
        variables.put("reference", "SAF-5D5N-01003 | 5 Days Zanzibar");
        variables.put("accentColor", brandAccent);

        return new TestEmailData(variables,
            "[TEST] Re: Seat Request | " + variables.get("airlineName") + " | 2 sectors from "
                + out.format(slash));
    }

    /** One sector of the sample, in the markup the live letter uses. */
    private String sector(LocalDate date, DateTimeFormatter slash, String route, String when, int seats) {
        return "<li style=\"margin: 2px 0\"><span style=\"color: #6b7280\">"
            + date.format(slash) + "</span> &ndash; <strong style=\"color: #111827\">"
            + route + "</strong> <span style=\"color: #6b7280\">&middot; " + when
            + " &middot; " + seats + " seats</span></li>";
    }

    /** One night of the sample meal plan, in the markup the live letter uses. */
    private String night(LocalDate date, DateTimeFormatter slash, String board) {
        return "<li style=\"margin: 2px 0\"><span style=\"color: #6b7280\">"
            + date.format(slash) + "</span> &ndash; <strong style=\"color: #111827\">"
            + board + "</strong></li>";
    }

    /**
     * Sample values for the chase - a property that has been silent for five days.
     *
     * Five, not one: a follow-up after a day reads as impatient, and the wording has to be checked
     * against a wait that justifies it. The rooms come through as the same HTML list the live path
     * builds, so the test exercises the real markup.
     */
    private TestEmailData generateAvailabilityChaseTestData(User user) {
        Map<String, String> variables = new HashMap<>();

        LocalDate askedOn = LocalDate.now().minusDays(5);
        LocalDate checkIn = LocalDate.now().plusMonths(5).withDayOfMonth(29);
        LocalDate checkOut = checkIn.plusDays(3);
        DateTimeFormatter slash = DateTimeFormatter.ofPattern("dd/MM/yyyy");
        DateTimeFormatter shortDate = DateTimeFormatter.ofPattern("d MMM yyyy");

        variables.put("greetingName", "Reservations Team");

        variables.put("accommodationName", "Tukaone Weavers Camp");
        variables.put("askedOn", askedOn.format(slash));
        variables.put("waitingDays", "5 days");
        variables.put("checkIn", checkIn.format(slash));
        variables.put("checkOut", checkOut.format(slash));
        variables.put("nights", "3");
        variables.put("guestCount", "5 Guests");
        variables.put("roomConfiguration",
            "<li style=\"margin: 2px 0\"><strong style=\"color: #111827\">2 &times;</strong> Double Room"
            + " <span style=\"color: #6b7280\">&middot; Standard Tent</span></li>"
            + "<li style=\"margin: 2px 0\"><strong style=\"color: #111827\">1 &times;</strong> Triple Room"
            + " <span style=\"color: #6b7280\">&middot; Standard Tent</span></li>");
        variables.put("reference", "SAF-14D13N-01003 | Ultimate Northern Tanzania, Culture & Zanzibar Beach");
        variables.put("accentColor", brandAccent);

        String subject = "[TEST] Re: Availability Request | " + variables.get("accommodationName")
            + " | " + checkIn.getDayOfMonth() + "-" + checkOut.format(shortDate);

        return new TestEmailData(variables, subject);
    }

    private TestEmailData generateSafariDetailsTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("MMMM dd, yyyy");

        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("safariCode", "SAF-7D6N-1007");
        variables.put("safariName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("startDate", now.plusMonths(2).format(dateFormatter));
        variables.put("endDate", now.plusMonths(2).plusDays(6).format(dateFormatter));
        variables.put("totalDays", "7");
        variables.put("totalNights", "6");
        variables.put("startLocation", "Arusha");
        variables.put("endLocation", "Arusha");
        variables.put("itineraryName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("state", "Confirmed");
        variables.put("daySummary",
            "<div class=\"detail-row\"><span class=\"detail-label\">Day 1 (Jun 15)</span><span class=\"detail-value\">Arrival in Arusha</span></div>" +
            "<div class=\"detail-row\"><span class=\"detail-label\">Day 2 (Jun 16)</span><span class=\"detail-value\">Tarangire National Park</span></div>" +
            "<div class=\"detail-row\"><span class=\"detail-label\">Day 3 (Jun 17)</span><span class=\"detail-value\">Lake Manyara National Park</span></div>" +
            "<div class=\"detail-row\"><span class=\"detail-label\">Day 4 (Jun 18)</span><span class=\"detail-value\">Ngorongoro Crater</span></div>" +
            "<div class=\"detail-row\"><span class=\"detail-label\">Day 5 (Jun 19)</span><span class=\"detail-value\">Serengeti National Park</span></div>" +
            "<div class=\"detail-row\"><span class=\"detail-label\">Day 6 (Jun 20)</span><span class=\"detail-value\">Serengeti Game Drives</span></div>" +
            "<div class=\"detail-row\"><span class=\"detail-label\">Day 7 (Jun 21)</span><span class=\"detail-value\">Departure from Arusha</span></div>");
        variables.put("specialRequests", "Vegetarian meals preferred. Would love to see the Great Migration.");
        /* a sample number, but the name on it has to be whoever is sending */
        variables.put("emergencyContact", "+255 700 123 456 (24/7 emergency line)");
        variables.put("sentDate", now.format(dateFormatter));

        return new TestEmailData(variables, "[TEST] Your Safari Details: SAF-7D6N-1007 - 7-Day Serengeti & Ngorongoro Safari");
    }

    private TestEmailData generateSafariCustomerMessageTestData(User user) {
        Map<String, String> variables = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("MMMM dd, yyyy");

        variables.put("customerName", user.getFirstName() + " " + user.getLastName());
        variables.put("safariCode", "SAF-7D6N-1007");
        variables.put("safariName", "7-Day Serengeti & Ngorongoro Safari");
        variables.put("startDate", now.plusMonths(2).format(dateFormatter));
        variables.put("endDate", now.plusMonths(2).plusDays(6).format(dateFormatter));
        variables.put("messageSubject", "Important Update: Vehicle Upgrade");
        variables.put("messageBody",
            "<p>We are pleased to inform you that we have upgraded your safari vehicle from a standard Land Cruiser to a <strong>pop-top Land Cruiser</strong> at no additional cost!</p>" +
            "<p>This vehicle features a hydraulic roof for 360-degree wildlife viewing and is equipped with:</p>" +
            "<ul><li>Charging ports for cameras and phones</li><li>Cool box for refreshments</li><li>Binoculars for each passenger</li></ul>" +
            "<p>Your driver-guide, <strong>Joseph Mollel</strong>, has over 15 years of experience in the Serengeti ecosystem and speaks English, French, and Swahili.</p>");
        variables.put("sentDate", now.format(dateFormatter));
        variables.put("senderName", "Ricksy Faby, Operations Manager");

        return new TestEmailData(variables, "[TEST] SAF-7D6N-1007 - Important Update: Vehicle Upgrade");
    }

    /**
     * @param html The HTML template content
     * @param variables Map of variable names to values
     * @return HTML with placeholders replaced
     */
    private String replacePlaceholders(String html, Map<String, String> variables) {
        String result = html;

        for (Map.Entry<String, String> entry : variables.entrySet()) {
            String placeholder = "{{" + entry.getKey() + "}}";
            String value = entry.getValue() != null ? entry.getValue() : "";
            result = result.replace(placeholder, value);
        }

        /*
         * Then the company, exactly as EmailTemplateRenderer does it for a real send. The sample
         * data above wins where the names collide, because a test is allowed to invent a customer -
         * it is not allowed to invent who is writing to them.
         */
        return companyPlaceholderRenderer.apply(result);
    }

    /**
     * Inner class to hold test email data
     */
    private static class TestEmailData {
        final Map<String, String> variables;
        final String subject;

        TestEmailData(Map<String, String> variables, String subject) {
            this.variables = variables;
            this.subject = subject;
        }
    }
}
