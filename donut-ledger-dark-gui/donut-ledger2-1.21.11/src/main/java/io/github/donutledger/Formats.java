package io.github.donutledger;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 金額と時刻の、表示用の整形。 */
public final class Formats {
    private static final DateTimeFormatter TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private Formats() {
    }

    public static String money(double value) {
        double abs = Math.abs(value);
        String sign = value < 0 ? "-" : "";
        if (abs >= 1_000_000_000_000.0) return sign + "$" + String.format(Locale.ROOT, "%.2fT", abs / 1e12);
        if (abs >= 1_000_000_000.0) return sign + "$" + String.format(Locale.ROOT, "%.2fB", abs / 1e9);
        if (abs >= 1_000_000.0) return sign + "$" + String.format(Locale.ROOT, "%.2fM", abs / 1e6);
        if (abs >= 10_000.0) return sign + "$" + String.format(Locale.ROOT, "%.2fK", abs / 1e3);
        return sign + "$" + String.format(Locale.ROOT, "%,.2f", abs);
    }

    /** 符号つき(+ または -)の金額。 */
    public static String signedMoney(double value) {
        return (value > 0 ? "+" : "") + money(value);
    }

    public static String time(long epochMillis) {
        return TIME.format(Instant.ofEpochMilli(epochMillis));
    }
}
