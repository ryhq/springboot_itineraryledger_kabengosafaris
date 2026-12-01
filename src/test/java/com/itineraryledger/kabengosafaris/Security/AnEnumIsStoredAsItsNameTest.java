package com.itineraryledger.kabengosafaris.Security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * That every enum field is stored as its NAME, and that the annotation saying so is still
 * attached to the field it was written for.
 *
 * <p>Hibernate's default for an enum is ORDINAL - an integer position - so a field that loses
 * its {@code @Enumerated(EnumType.STRING)} does not fail to compile and does not fail a unit
 * test. It changes the expected column type from varchar to tinyint, and the first thing that
 * notices is {@code ddl-auto=validate} on a production boot:
 *
 * <pre>
 * Schema-validation: wrong column type encountered in column [markup_type] in table [airlines];
 * found [varchar], but expecting [tinyint]
 * </pre>
 *
 * <p>That is how this test came to exist. A new field was inserted into {@code Airline} directly
 * between {@code @Enumerated(EnumType.STRING)} and the {@code markupType} it annotated, which
 * silently handed the annotation to the new field - where it means nothing on a {@code @ManyToOne}
 * - and left markupType on the default. The canary refused to start and rolled back, which is the
 * system working; finding it here instead costs a minute rather than a release.
 *
 * <p>Storing an ordinal is also wrong on its own terms: reorder the constants and every row in the
 * table means something different, with nothing to indicate it.
 */
class AnEnumIsStoredAsItsNameTest {

    private static final Path ENTITIES = Path.of("src/main/java/com/itineraryledger/kabengosafaris");

    @Test
    @DisplayName("no enum is stored as a position in the constant list")
    void nothingIsOrdinal() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : javaFiles()) {
            String body = Files.readString(file);
            if (body.contains("EnumType.ORDINAL")) {
                offenders.add(file.getFileName() + " stores an enum as ORDINAL, so reordering the "
                    + "constants silently changes what every existing row means");
            }
        }
        assertTrue(offenders.isEmpty(), String.join("\n  ", offenders));
    }

    @Test
    @DisplayName("every @Enumerated still sits on the field it was written for")
    void theAnnotationIsAttachedToItsField() throws IOException {
        List<String> offenders = new ArrayList<>();

        for (Path file : javaFiles()) {
            List<String> lines = Files.readAllLines(file);
            for (int i = 0; i < lines.size(); i++) {
                if (!lines.get(i).trim().startsWith("@Enumerated")) continue;

                /*
                 * Walk forward past the other annotations on the same field. Anything else before
                 * the declaration - a comment, a blank line, a javadoc - means something was
                 * inserted in between, and the annotation now belongs to whatever follows it.
                 */
                String found = null;
                for (int j = i + 1; j < lines.size(); j++) {
                    String line = lines.get(j).trim();
                    if (line.startsWith("@")) continue;
                    found = line;
                    break;
                }

                if (found == null || !found.startsWith("private ")) {
                    offenders.add(file.getFileName() + ":" + (i + 1)
                        + " - @Enumerated is followed by \"" + found + "\" rather than the field it "
                        + "annotates. Whatever was inserted between them took the annotation, and "
                        + "the enum beneath now defaults to ORDINAL: a varchar column against a "
                        + "tinyint mapping, which only ddl-auto=validate on a real boot will say.");
                }
            }
        }

        assertTrue(offenders.isEmpty(), String.join("\n  ", offenders));
    }

    private static List<Path> javaFiles() throws IOException {
        try (Stream<Path> walk = Files.walk(ENTITIES)) {
            return walk.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }
}
