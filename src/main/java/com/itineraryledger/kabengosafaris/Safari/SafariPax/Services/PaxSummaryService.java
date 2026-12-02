package com.itineraryledger.kabengosafaris.Safari.SafariPax.Services;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.itineraryledger.kabengosafaris.Safari.SafariPax.Entity.SafariPax;
import com.itineraryledger.kabengosafaris.Safari.SafariPax.Repository.SafariPaxRepository;

import lombok.RequiredArgsConstructor;

/**
 * Who is travelling, in one sentence: "4 non-resident adults, 1 resident child".
 *
 * <p>Every letter to a supplier needs it and every one of them needs it worded the same way. A
 * lodge quoting without residency is quoting blind - rate and permit both turn on it - and an
 * airline prices a child differently, so the same line saves the same round trip in both letters.
 *
 * <p>It lives here rather than in either letter because the second one would have copied it, and a
 * copy of this drifts somewhere a customer eventually reads.
 */
@Service
@RequiredArgsConstructor
public class PaxSummaryService {

    private final SafariPaxRepository paxRepository;

    /** The total, and the sentence. */
    public record Summary(int total, String text) {}

    public Summary of(Long safariId) {
        List<SafariPax> rows = paxRepository.findBySafariId(safariId);
        int total = rows.stream().mapToInt(row -> row.getCount() != null ? row.getCount() : 0).sum();
        if (rows.isEmpty()) return new Summary(total, "Not recorded on this safari yet");

        Map<String, Map<String, Integer>> byNation = new LinkedHashMap<>();
        for (SafariPax row : rows) {
            String nation = row.getNationCategory() != null && row.getNationCategory().getName() != null
                ? row.getNationCategory().getName() : "Unspecified";
            String age = row.getAgeCategory() != null && row.getAgeCategory().getName() != null
                ? row.getAgeCategory().getName() : "Guest";
            byNation.computeIfAbsent(nation, key -> new LinkedHashMap<>())
                .merge(age, row.getCount() != null ? row.getCount() : 0, Integer::sum);
        }

        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Map<String, Integer>> nation : byNation.entrySet()) {
            int nationTotal = nation.getValue().values().stream().mapToInt(Integer::intValue).sum();
            if (nation.getValue().size() == 1) {
                Map.Entry<String, Integer> only = nation.getValue().entrySet().iterator().next();
                /* "4 non-resident adults" reads better than "4 non-residents (4 adults)" */
                parts.add(nationTotal + " " + nation.getKey().toLowerCase()
                    + " " + plural(only.getKey(), only.getValue()));
            } else {
                List<String> ages = new ArrayList<>();
                nation.getValue().forEach((age, count) -> ages.add(count + " " + plural(age, count)));
                parts.add(nationTotal + " " + plural(nation.getKey(), nationTotal)
                    + " (" + String.join(", ", ages) + ")");
            }
        }
        return new Summary(total, String.join(", ", parts));
    }

    private String plural(String word, int count) {
        String lower = word.toLowerCase();
        return count == 1 ? lower : lower + "s";
    }
}
