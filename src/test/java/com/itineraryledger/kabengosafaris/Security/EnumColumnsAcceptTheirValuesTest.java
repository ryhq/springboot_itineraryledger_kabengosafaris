package com.itineraryledger.kabengosafaris.Security;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * That every Java enum value is one the database column will actually accept.
 *
 * MySQL stores several of these columns as `enum(...)`, so a value the COLUMN has never heard of is
 * rejected however valid it is in Java. Adding a constant is therefore a schema change, and forgetting
 * the migration does not fail the build, does not fail a unit test, and does not fail until the
 * application tries to write the value - which for anything seeded at boot means the application
 * never starts.
 *
 * That has now happened three times: asset_kind when the email logos were added, category when the bill
 * reminders were, and item_type when flights became a line on a quote and an invoice. The second one took a failed deploy and a canary rollback to find, because the only
 * test that boots the Spring context is @Disabled for want of a real MySQL - so nothing here notices
 * that the application cannot start.
 *
 * This needs no database. It reads the migrations, applies them in order so the latest definition of
 * a column wins, and compares each against the Java enum that writes to it.
 */
class EnumColumnsAcceptTheirValuesTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    /**
     * Which Java enum feeds which column.
     *
     * Written out rather than discovered. A column added without a line here is a column nobody
     * checked, and the point of the list is that adding one is a decision somebody makes on purpose.
     */
    private static final Map<String, Class<? extends Enum<?>>> WRITERS = new LinkedHashMap<>();
    static {
        WRITERS.put("notification_settings.category",
            com.itineraryledger.kabengosafaris.NotificationSetting.NotificationSetting.Category.class);
        WRITERS.put("company_assets.asset_kind",
            com.itineraryledger.kabengosafaris.CompanyProfile.Entity.CompanyAsset.AssetKind.class);
        WRITERS.put("expenses.status",
            com.itineraryledger.kabengosafaris.Expense.Enums.ExpenseStatus.class);
        /*
         * And a third time, with FLIGHT. The Java constants shipped in the commit that taught the
         * engines to price a flight; V20 is the migration that should have gone with them. Between
         * the two, every attempt to write a flight line failed at the database and a quote's
         * recalculate answered 500 with nothing in it to name the column.
         */
        WRITERS.put("quote_items.item_type",
            com.itineraryledger.kabengosafaris.Quote.Enums.QuoteItemType.class);
        WRITERS.put("invoice_line_items.item_type",
            com.itineraryledger.kabengosafaris.Invoice.Enums.InvoiceItemType.class);
        /*
         * A fourth and a fifth, found together. ON_HOLD was added so an invoice could be corrected
         * in place instead of being argued with by a credit note; it deployed clean and failed on
         * the first hold. Looking for others turned up PENDING_CONFIRMATION, which V12 has needed
         * since double opt-in shipped: every subscription on both public newsletter forms has been
         * failing at commit ever since, on a page nobody signs up on often enough to notice.
         *
         * The curated list did not catch the newsletter one, because nobody had listed that column.
         * That is what everyEnumColumnIsChecked below is for.
         */
        WRITERS.put("invoices.status",
            com.itineraryledger.kabengosafaris.Invoice.Enums.InvoiceStatus.class);
        WRITERS.put("newsletter_subscriptions.status",
            com.itineraryledger.kabengosafaris.Newsletter.Entity.SubscriptionStatus.class);
        /*
         * A sixth, and this one was caught before it shipped rather than after - by
         * everyEnumColumnIsChecked, on the same afternoon the Java constant was added. A flight on
         * a safari day had been priced into every estimate carrying one and billed by nobody,
         * because FLIGHT was not a thing a bill could point at; adding it to the Java enum without
         * V41 would have rejected every flight bill at commit with a truncation error naming
         * neither the column nor the value.
         */
        WRITERS.put("expense_allocations.subject_type",
            com.itineraryledger.kabengosafaris.Expense.Enums.ExpenseSubjectType.class);
    }

    /** The last definition each `table.column` was given, migrations applied in order. */
    private Map<String, Set<String>> columnsAfterEveryMigration() throws IOException {
        Map<String, Set<String>> columns = new LinkedHashMap<>();

        List<Path> files;
        try (Stream<Path> found = Files.list(MIGRATIONS)) {
            files = found.filter(f -> f.toString().endsWith(".sql"))
                .sorted(java.util.Comparator.comparingInt(this::versionOf))
                .toList();
        }

        Pattern createTable = Pattern.compile("create table (\\w+) \\((.*?)\\) engine", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
        Pattern enumColumn = Pattern.compile("(\\w+) enum \\(([^)]*)\\)", Pattern.CASE_INSENSITIVE);
        Pattern alter = Pattern.compile(
            "alter table\\s+(\\w+)\\s+modify column\\s+(\\w+)\\s+enum\\s*\\(([^)]*)\\)",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

        for (Path file : files) {
            String sql = Files.readString(file);

            Matcher tables = createTable.matcher(sql);
            while (tables.find()) {
                String table = tables.group(1);
                Matcher cols = enumColumn.matcher(tables.group(2));
                while (cols.find()) {
                    columns.put(table + "." + cols.group(1), valuesIn(cols.group(2)));
                }
            }

            Matcher altered = alter.matcher(sql);
            while (altered.find()) {
                columns.put(altered.group(1) + "." + altered.group(2), valuesIn(altered.group(3)));
            }
        }
        return columns;
    }

    private int versionOf(Path file) {
        Matcher m = Pattern.compile("^V(\\d+)__").matcher(file.getFileName().toString());
        return m.find() ? Integer.parseInt(m.group(1)) : Integer.MAX_VALUE;
    }

    private Set<String> valuesIn(String list) {
        Set<String> values = new TreeSet<>();
        Matcher m = Pattern.compile("'([^']*)'").matcher(list);
        while (m.find()) values.add(m.group(1));
        return values;
    }

    @Test
    @DisplayName("every enum constant is a value its column accepts")
    void noConstantTheDatabaseWouldRefuse() throws IOException {
        Map<String, Set<String>> columns = columnsAfterEveryMigration();
        List<String> problems = new ArrayList<>();

        for (Map.Entry<String, Class<? extends Enum<?>>> entry : WRITERS.entrySet()) {
            Set<String> accepted = columns.get(entry.getKey());
            if (accepted == null) {
                problems.add(entry.getKey() + " - no enum column by that name in any migration");
                continue;
            }
            for (Enum<?> constant : entry.getValue().getEnumConstants()) {
                if (!accepted.contains(constant.name())) {
                    problems.add(entry.getKey() + " would refuse " + constant.name()
                        + " (it accepts " + accepted + ") - add a migration widening the column");
                }
            }
        }

        assertTrue(problems.isEmpty(),
            "A Java enum value that the database column does not accept is rejected at write time. "
                + "For anything seeded at boot that means the application never starts: " + problems);
    }

    @Test
    @DisplayName("the mapping covers every enum column a migration has widened")
    void widenedColumnsAreAccountedFor() throws IOException {
        /*
         * A column somebody has already had to ALTER is a column whose Java enum grows - exactly the
         * ones worth watching. If one is widened and never listed above, this test says so rather
         * than quietly checking two of three.
         */
        List<String> widened = new ArrayList<>();
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".sql")).toList()) {
                Matcher m = Pattern.compile(
                    "alter table\\s+(\\w+)\\s+modify column\\s+(\\w+)\\s+enum",
                    Pattern.CASE_INSENSITIVE).matcher(Files.readString(file));
                while (m.find()) {
                    String key = m.group(1) + "." + m.group(2);
                    if (!WRITERS.containsKey(key) && !widened.contains(key)) widened.add(key);
                }
            }
        }

        assertTrue(widened.isEmpty(),
            "These enum columns have been widened by a migration but no Java enum is checked against "
                + "them. Add them to WRITERS: " + widened);
    }

    @Test
    @DisplayName("and the same check, over every enum column, found rather than listed")
    void everyEnumColumnIsChecked() throws Exception {
        /*
         * WRITERS carries intent: somebody decided that column was worth watching. Its weakness is
         * that a column nobody thought about is a column nobody checks, which is exactly how
         * newsletter_subscriptions.status went four migrations with a value it would refuse.
         *
         * So this walks the entities instead of a list. Every @Enumerated(STRING) field is matched
         * to its table and column by the same naming rules Hibernate used to generate the baseline,
         * and checked against what the migrations leave the column accepting. A column the mapping
         * cannot resolve is skipped rather than guessed at, which is why the curated list stays.
         */
        Map<String, Set<String>> columns = columnsAfterEveryMigration();
        List<String> problems = new ArrayList<>();
        int checked = 0;

        for (Class<?> entity : entities()) {
            String table = tableOf(entity);
            for (java.lang.reflect.Field field : fieldsOf(entity)) {
                Enumerated enumerated = field.getAnnotation(Enumerated.class);
                if (enumerated == null || enumerated.value() != EnumType.STRING) continue;
                if (!field.getType().isEnum()) continue;

                Set<String> accepted = columns.get(table + "." + columnOf(field));
                if (accepted == null) continue; // a varchar column, or one this mapping cannot place

                checked++;
                for (Object constant : field.getType().getEnumConstants()) {
                    String name = ((Enum<?>) constant).name();
                    if (!accepted.contains(name)) {
                        problems.add(entity.getSimpleName() + "." + field.getName() + " writes " + name
                            + " but " + table + "." + columnOf(field) + " accepts " + accepted);
                    }
                }
            }
        }

        assertTrue(checked > 20, "only resolved " + checked + " enum columns; the entity scan is broken");
        assertTrue(problems.isEmpty(),
            "Rejected at write time, as a truncation error raised on commit rather than where the "
                + "field was set, so nothing in the message names the column: " + problems);
    }

    private static List<Class<?>> entities() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner =
            new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));

        List<Class<?>> found = new ArrayList<>();
        for (BeanDefinition definition
                : scanner.findCandidateComponents("com.itineraryledger.kabengosafaris")) {
            found.add(Class.forName(definition.getBeanClassName()));
        }
        return found;
    }

    private static List<java.lang.reflect.Field> fieldsOf(Class<?> type) {
        List<java.lang.reflect.Field> fields = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            fields.addAll(List.of(c.getDeclaredFields()));
        }
        return fields;
    }

    private static String tableOf(Class<?> entity) {
        Table table = entity.getAnnotation(Table.class);
        return table != null && !table.name().isBlank() ? table.name() : snake(entity.getSimpleName());
    }

    private static String columnOf(java.lang.reflect.Field field) {
        Column column = field.getAnnotation(Column.class);
        return column != null && !column.name().isBlank() ? column.name() : snake(field.getName());
    }

    /** Spring Boot's default physical naming strategy, which is what produced the baseline. */
    private static String snake(String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase();
    }
}
