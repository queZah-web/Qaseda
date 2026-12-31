package com.fastclick.app;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Makes sense of recognised text and compares it with the wanted minimums. Pure Java, unit tested. */
final class Numbers {
    static final long NONE = -1;

    private static final String SEP = " ,.'’٬\u00A0\u202F";
    /** Groups of three digits, where some separators may have been missed; or plain digits with an optional fraction; then an optional K, M or B. */
    private static final Pattern NUMBER = Pattern.compile(
            "(?<![\\d])(?:(\\d{1,12}(?:[" + SEP + "]{1,2}(?:\\d{3})+)+)(?!\\d)|(\\d{1,15})(?:[.,](\\d{1,2})(?!\\d))?)"
                    + "(?:\\s?([KkMmBb])(?![A-Za-z]))?");

    /** The largest number in the text, or NONE. */
    static long parse(String text) {
        long best = NONE;
        for (String line : text.split("\n")) {
            Matcher m = NUMBER.matcher(fix(line));
            while (m.find()) {
                String unit = m.group(4) == null ? "" : m.group(4).toUpperCase(Locale.ROOT);
                double scale = unit.equals("K") ? 1e3 : unit.equals("M") ? 1e6 : unit.equals("B") ? 1e9 : 1;
                double v;
                if (m.group(1) != null) {
                    String digits = m.group(1).replaceAll("\\D", "");
                    if (digits.length() > 15) continue;
                    v = Double.parseDouble(digits);
                } else {
                    v = Double.parseDouble(m.group(2) + (m.group(3) == null ? "" : "." + m.group(3)));
                }
                best = Math.max(best, Math.round(Math.floor(v * scale + 1e-6)));
            }
        }
        return best;
    }

    private static final Pattern MARKED = Pattern.compile("[xX×✕*]\\s?([0-9OoQDIl|iSsZzB]{1,5})(?![A-Za-z0-9])");

    /** How many are left, as in "x30", or NONE. Unlike in parse, a single letter can be the whole number. */
    static long count(String text) {
        for (String line : text.split("\n")) {
            Matcher m = MARKED.matcher(line);
            String found = m.find() ? m.group(1) : line.trim();
            if (found.length() > 1 && found.equals(line.trim())) continue;
            StringBuilder b = new StringBuilder();
            for (char c : found.toCharArray()) {
                int at = "OoQDIl|iSsZzB".indexOf(c);
                b.append(at < 0 ? c : "0000111155228".charAt(at));
            }
            if (b.toString().matches("\\d{1,5}")) return Long.parseLong(b.toString());
        }
        long v = parse(text);
        return v > 99_999 ? NONE : v;
    }

    /** Whether a number is written like an amount. */
    static boolean marked(String text) {
        return MARKED.matcher(text).find();
    }

    /** Letters that game fonts make look like digits, corrected only where they touch a digit. */
    private static String fix(String s) {
        char[] c = s.toCharArray();
        for (int i = 0; i < c.length; i++) {
            if (c[i] >= '٠' && c[i] <= '٩') c[i] = (char) ('0' + c[i] - '٠');
            if (c[i] >= '۰' && c[i] <= '۹') c[i] = (char) ('0' + c[i] - '۰');
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int k = 0; k < c.length; k++) {
                int i = pass == 0 ? k : c.length - 1 - k;
                int at = "OoQDIl|iSsZz".indexOf(c[i]);
                if (at < 0) continue;
                if (digit(c, i - 1) || digit(c, i + 1)
                        || (sep(c, i - 1) && digit(c, i - 2)) || (sep(c, i + 1) && digit(c, i + 2))) {
                    c[i] = "000011115522".charAt(at);
                }
            }
        }
        return new String(c);
    }

    private static boolean digit(char[] c, int i) {
        return i >= 0 && i < c.length && c[i] >= '0' && c[i] <= '9';
    }

    private static boolean sep(char[] c, int i) {
        return i >= 0 && i < c.length && (c[i] == ',' || c[i] == '.');
    }

    /**
     * 1 when the numbers are good enough, -1 when they are not, 0 when it is too early to tell.
     * A value equal to its minimum counts as enough. Unread numbers never count.
     */
    static int decide(long[] values, long[] minimums, boolean any, boolean lastChance) {
        int good = 0, bad = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == NONE) continue;
            if (values[i] >= minimums[i]) good++; else bad++;
        }
        if (any ? good > 0 : good == values.length) return 1;
        if (any ? bad == values.length : bad > 0) return -1;
        return lastChance ? -1 : 0;
    }

    /** The values that also came up in one of the two readings before; the others become NONE. */
    static long[] stable(long[] now, long[] before, long[] earlier) {
        long[] out = new long[now.length];
        for (int i = 0; i < out.length; i++) {
            boolean same = before != null && now[i] == before[i] || earlier != null && now[i] == earlier[i];
            out[i] = same ? now[i] : NONE;
        }
        return out;
    }

    static String show(long v) {
        return v == NONE ? "—" : String.format(Locale.US, "%,d", v);
    }

    private Numbers() {}
}
