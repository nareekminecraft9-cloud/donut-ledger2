package io.github.donutledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 金額・時刻・文字列の表示用フォーマッタ。 */
public final class Formats {
    private static final DateTimeFormatter TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter SHORT_TIME =
        DateTimeFormatter.ofPattern("MM/dd HH:mm").withZone(ZoneId.systemDefault());

    private Formats() {
    }

    public static String money(BigDecimal value) {
        if (value == null) return "不明";
        return money(value.doubleValue());
    }

    public static String money(double value) {
        double abs = Math.abs(value);
        String sign = value < 0 ? "-" : "";
        if (abs >= 1_000_000_000_000.0) return sign + "$" + String.format(Locale.ROOT, "%.2fT", abs / 1e12);
        if (abs >= 1_000_000_000.0) return sign + "$" + String.format(Locale.ROOT, "%.2fB", abs / 1e9);
        if (abs >= 1_000_000.0) return sign + "$" + String.format(Locale.ROOT, "%.2fM", abs / 1e6);
        if (abs >= 10_000.0) return sign + "$" + String.format(Locale.ROOT, "%.2fK", abs / 1e3);
        if (abs == Math.rint(abs)) return sign + "$" + String.format(Locale.ROOT, "%,.0f", abs);
        return sign + "$" + String.format(Locale.ROOT, "%,.2f", abs);
    }

    public static String signedMoney(BigDecimal value) {
        if (value == null) return "不明";
        return signedMoney(value.doubleValue());
    }

    public static String signedMoney(double value) {
        return (value > 0 ? "+" : "") + money(value);
    }

    public static String time(long epochMillis) {
        return TIME.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String shortTime(long epochMillis) {
        return SHORT_TIME.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String truncate(String s, int maxChars) {
        if (s == null) return "";
        if (s.length() <= maxChars) return s;
        return maxChars <= 3 ? s.substring(0, maxChars) : s.substring(0, maxChars - 3) + "...";
    }
}
