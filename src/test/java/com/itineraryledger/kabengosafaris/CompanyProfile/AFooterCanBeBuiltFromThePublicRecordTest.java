package com.itineraryledger.kabengosafaris.CompanyProfile;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Everything a website footer shows is readable without a token, or it will be hard-coded again.
 *
 * <p>Both footers used to be literals: the name, the address, the office number and the Instagram
 * URL were typed into {@code Footer.tsx} in two separate repositories. They drifted, as copies do.
 * The website said +255 786 345 408 while the company record said +255 786 345 409 and the
 * invoices printed a third number, so a client holding a quotation and looking at the site saw two
 * different businesses.
 *
 * <p>They now read {@code /api/public/company}. That only stays true while the endpoint carries
 * the whole set: a footer that fetches four fields and hard-codes the fifth is the same bug with
 * fewer places to look for it, and the field left behind is the one nobody remembers to update.
 *
 * <p>This reads the service rather than standing up the application, because what is being pinned
 * is which keys the payload names - not what this particular company happens to have filled in.
 */
class AFooterCanBeBuiltFromThePublicRecordTest {

    private static final Path GET_SERVICE = Path.of(
        "src/main/java/com/itineraryledger/kabengosafaris/CompanyProfile/Services/"
            + "CompanyProfileGetService.java");

    /** Everything the two footers draw, in the words the payload uses. */
    private static final List<String> FOOTER_NEEDS =
        List.of("name", "tagline", "email", "phone", "address", "website", "socials", "logoUrl");

    @Test
    @DisplayName("the public payload names every field a footer draws")
    void nothingTheFooterNeedsIsPrivate() throws IOException {
        String body = publicCompanyMethod();

        List<String> missing = new ArrayList<>();
        for (String field : FOOTER_NEEDS) {
            if (!body.contains("payload.put(\"" + field + "\"")) missing.add(field);
        }

        assertTrue(missing.isEmpty(),
            "getPublicCompany() does not expose " + missing + ", so a footer would have to hard "
                + "code it and it would drift from the record the office actually edits");
    }

    @Test
    @DisplayName("the social links are there, which is what sends a visitor to Instagram")
    void theLinksTravelWithTheContactDetails() throws IOException {
        /*
         * The contact details were public and the links beside them were not, so the first attempt
         * at a live footer would have put a fetched phone number next to a typed Instagram URL.
         * Half a record read from source is worse than none: the half nobody updated is the half
         * nobody remembers is there.
         */
        assertTrue(publicCompanyMethod().contains("snapshot.socials()"),
            "the social profiles are not on the public company payload, so the footer's icon row "
                + "cannot come from the record");
    }

    @Test
    @DisplayName("nothing private rides along with it")
    void theTaxNumbersStayBehindTheToken() throws IOException {
        /*
         * The controller's own promise: registration, licence and tax numbers belong to documents,
         * which are handed to a client deliberately, not to anybody who loads the home page.
         */
        String body = publicCompanyMethod();
        for (String secret : List.of("tin", "vrn", "registrationNumber", "licenceNumber")) {
            assertTrue(!body.contains("payload.put(\"" + secret + "\""),
                secret + " is on the public company payload, where any visitor can read it");
        }
    }

    /** The body of {@code getPublicCompany()}, up to the next method. */
    private static String publicCompanyMethod() throws IOException {
        String source = Files.readString(GET_SERVICE);
        int start = source.indexOf("getPublicCompany()");
        assertTrue(start > 0, "getPublicCompany is gone or renamed; the footers call it");
        int end = source.indexOf("return ResponseEntity.ok(", start);
        return source.substring(start, end > 0 ? end : source.length());
    }
}
