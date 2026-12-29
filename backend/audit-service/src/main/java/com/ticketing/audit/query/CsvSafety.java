package com.ticketing.audit.query;

/** CSV cell encoding that neutralizes spreadsheet formula injection (OWASP): a cell that could start a formula is prefixed with an apostrophe. */
public final class CsvSafety {
    private CsvSafety() {
    }

    public static String cell(String value) {
        String v = value == null ? "" : value;
        if (!v.isEmpty()) {
            char c = v.charAt(0);
            if (c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r' || c == '\n' || c == '|' || c == '%') {
                v = "'" + v;
            }
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }
}
