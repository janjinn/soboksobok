package com.ssafy.sobok.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ssafy.sobok.dto.ConsumptionAnalysisDtos.*;
import com.ssafy.sobok.mapper.ExpenseStatsMapper;

@Service
public class ConsumptionAnalysisService {
    private final ExpenseStatsMapper stats;

    public ConsumptionAnalysisService(ExpenseStatsMapper stats) { this.stats = stats; }

    private static final class Amounts {
        long amount;
        long previous;
        long currentCount;
        long previousCount;
        long fixed;
        long variable;
        long unclassified;

        void add(ClassifiedTotal row, boolean current) {
            if (current) {
                amount += row.amount();
                currentCount += row.lineCount();
                switch (row.spendingType()) {
                    case "FIXED" -> fixed += row.amount();
                    case "VARIABLE" -> variable += row.amount();
                    default -> unclassified += row.amount();
                }
            } else {
                previous += row.amount();
                previousCount += row.lineCount();
            }
        }
    }

    private static final class Group {
        final Long id;
        final String name;
        final Amounts values = new Amounts();
        final Map<Long, Group> children = new LinkedHashMap<>();
        Group(Long id, String name) { this.id = id; this.name = name; }
    }

    @Transactional(readOnly = true)
    public MonthlyPattern analyze(Long userId, YearMonth month) {
        Map<Long, Group> groups = new LinkedHashMap<>();
        Map<String, Amounts> tags = new LinkedHashMap<>();
        tags.put("FIXED", new Amounts());
        tags.put("VARIABLE", new Amounts());
        Amounts totals = new Amounts();

        for (var row : stats.categoryPatterns(userId, month)) {
            boolean current = row.period().equals(month.toString());
            totals.add(row, current);
            var parent = groups.computeIfAbsent(row.parentId(), id -> new Group(id, row.parentName()));
            parent.values.add(row, current);
            parent.children.computeIfAbsent(row.categoryId(), id -> new Group(id, row.categoryName()))
                    .values.add(row, current);
            tags.computeIfAbsent(row.spendingType(), key -> new Amounts()).add(row, current);
        }

        boolean comparable = totals.previousCount > 0;
        boolean categoryShares = validShares(groups.values().stream().map(g -> g.values).toList(), totals.amount);
        List<CategoryPattern> categories = new ArrayList<>();
        for (var parent : groups.values()) {
            boolean childShares = validShares(parent.children.values().stream().map(g -> g.values).toList(), parent.values.amount);
            var children = parent.children.values().stream()
                    .map(child -> category(child, parent.values.amount, childShares, comparable, List.of()))
                    .sorted(categoryOrder()).toList();
            categories.add(category(parent, totals.amount, categoryShares, comparable, children));
        }
        categories.sort(categoryOrder());

        boolean tagShares = validShares(new ArrayList<>(tags.values()), totals.amount);
        var types = tags.entrySet().stream().map(entry -> {
            var values = entry.getValue();
            return new TypePattern(entry.getKey(), values.amount,
                    tagShares ? percent(values.amount, totals.amount) : null,
                    comparable ? values.previous : null,
                    comparable ? values.amount - values.previous : null,
                    comparable ? change(values.amount, values.previous) : null);
        }).toList();

        return new MonthlyPattern(month.toString(), totals.amount,
                comparable ? totals.previous : null, comparable ? totals.amount - totals.previous : null,
                comparable ? change(totals.amount, totals.previous) : null,
                totals.currentCount > 0, comparable, List.copyOf(categories), types);
    }

    private CategoryPattern category(Group group, long denominator, boolean shares,
                                     boolean comparable, List<CategoryPattern> children) {
        var value = group.values;
        return new CategoryPattern(group.id, group.name, value.amount,
                shares ? percent(value.amount, denominator) : null,
                comparable ? value.previous : null, comparable ? value.amount - value.previous : null,
                comparable ? change(value.amount, value.previous) : null,
                value.fixed, value.variable, value.unclassified,
                value.currentCount > 0, value.previousCount > 0, children);
    }

    private Comparator<CategoryPattern> categoryOrder() {
        return Comparator.comparingLong(CategoryPattern::amount).reversed()
                .thenComparing(CategoryPattern::categoryId, Comparator.nullsLast(Comparator.naturalOrder()));
    }

    private boolean validShares(List<Amounts> values, long total) {
        return total > 0 && values.stream().allMatch(value -> value.amount >= 0);
    }

    private BigDecimal change(long current, long previous) {
        return previous > 0 ? percent(current - previous, previous) : null;
    }

    private BigDecimal percent(long amount, long denominator) {
        return BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }
}
