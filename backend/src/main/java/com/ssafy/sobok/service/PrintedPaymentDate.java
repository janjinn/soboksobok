package com.ssafy.sobok.service;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.regex.Pattern;

/** Keep readable components and mark date/time defaults as estimates for review. */
public record PrintedPaymentDate(LocalDateTime complete, String partial, boolean defaulted, String original) {
    private static final String TIME = "(?:[ T]([\\d?]{1,2})(?::([\\d?]{1,2}))?(?::([\\d?]{1,2}))?)?";
    private static final Pattern FULL = Pattern.compile("^([\\d?]{4})[-./]([\\d?]{1,2})[-./]([\\d?]{1,2})" + TIME + "$");
    private static final Pattern PARTIAL = Pattern.compile("^([\\d?]{1,2})[-./]([\\d?]{1,2})" + TIME + "$");

    public static PrintedPaymentDate parse(String value) {
        return parse(value, LocalDateTime.now(ZoneId.of("Asia/Seoul")));
    }

    public static PrintedPaymentDate parse(String value, LocalDateTime reference) {
        reference = reference.withNano(0);
        if (value == null || value.isBlank()) return new PrintedPaymentDate(reference, null, true, value);
        String text = value.trim();
        String original = text;
        if (text.matches("[\\d?]{4}[-./][\\d?]{1,2}")) text += "-??";
        else if (text.matches("\\d{4}")) text += "-??-??";
        else if (text.matches("[\\d?]{1,2}:[\\d?]{1,2}(?::[\\d?]{1,2})?")) text = "????-??-??T" + text;
        var match = FULL.matcher(text);
        boolean full = match.matches();
        if (!full) {
            match = PARTIAL.matcher(text);
            if (!match.matches()) return new PrintedPaymentDate(reference, null, true, text);
        }
        boolean[] changed = {false};
        String yearText = full ? match.group(1) : null;
        int offset = full ? 1 : 0;
        int year = component(yearText, 1000, 9999, reference.getYear(), changed);
        int month = component(match.group(1 + offset), 1, 12, reference.getMonthValue(), changed);
        int day = component(match.group(2 + offset), 1, 31, reference.getDayOfMonth(), changed);
        int maxDay = YearMonth.of(year, month).lengthOfMonth();
        if (day > maxDay) {
            day = Math.min(reference.getDayOfMonth(), maxDay);
            changed[0] = true;
        }
        String hourText = match.group(3 + offset);
        int hour = component(hourText, 0, 23, reference.getHour(), changed);
        int minute = component(match.group(4 + offset), 0, 59, reference.getMinute(), changed);
        String seconds = match.group(5 + offset);
        // Printed HH:mm is conventionally normalized to HH:mm:00; an absent whole time uses now.
        int second = hourText != null && seconds == null ? 0
                : component(seconds, 0, 59, reference.getSecond(), changed);
        var completed = LocalDateTime.of(year, month, day, hour, minute, second);
        String partial = yearText == null || yearText.contains("?")
                ? String.format(java.util.Locale.ROOT, "%02d-%02dT%02d:%02d:%02d", month, day, hour, minute, second) : null;
        return new PrintedPaymentDate(completed, partial, changed[0], original);
    }

    private static int component(String text, int min, int max, int fallback, boolean[] changed) {
        if (text != null && text.matches("\\d+")) {
            int value = Integer.parseInt(text);
            if (value >= min && value <= max) return value;
        }
        changed[0] = true;
        return fallback;
    }
}
