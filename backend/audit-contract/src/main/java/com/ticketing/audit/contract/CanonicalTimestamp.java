package com.ticketing.audit.contract;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Producer-side timestamp normalization (doc 06): UTC, exactly three fractional digits, extra digits truncated (never rounded). */
public final class CanonicalTimestamp {
    public static final Pattern CANONICAL = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z$");
    private static final Pattern INPUT = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d+))?(Z|[+-]\\d{2}:\\d{2})");

    private CanonicalTimestamp() {
    }

    public static boolean isCanonical(String s) {
        return CANONICAL.matcher(s).matches();
    }

    public static String normalize(String s) {
        Matcher m = INPUT.matcher(s);
        if (!m.matches()) {
            throw new ContractException("TIMESTAMP_SYNTAX");
        }
        String frac = m.group(7) == null ? "" : m.group(7);
        int millis = Integer.parseInt((frac + "000").substring(0, 3));
        String z = m.group(8);
        int offsetMinutes = z.equals("Z") ? 0 : (z.charAt(0) == '+' ? 1 : -1) * (Integer.parseInt(z.substring(1, 3)) * 60 + Integer.parseInt(z.substring(4, 6)));
        LocalDateTime utc;
        try {
            utc = LocalDateTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6))).minusMinutes(offsetMinutes);
        } catch (DateTimeException e) {
            throw new ContractException("TIMESTAMP_SYNTAX");
        }
        return String.format("%04d-%02d-%02dT%02d:%02d:%02d.%03dZ", utc.getYear(), utc.getMonthValue(), utc.getDayOfMonth(),
                utc.getHour(), utc.getMinute(), utc.getSecond(), millis);
    }
}
