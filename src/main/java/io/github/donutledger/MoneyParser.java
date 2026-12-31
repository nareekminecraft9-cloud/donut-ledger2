package io.github.donutledger;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * BigDecimal を用いた高精度な金額パーサー。
 * "$30", "$ 1.9K", "$13.1K", "$1.4M", "$1B", "$2.5T" などに対応する。
 */
public final class MoneyParser {
    private static final BigDecimal K = new BigDecimal("1000");
    private static final BigDecimal M = new BigDecimal("1000000");
    private static final BigDecimal B = new BigDecimal("1000000000");
    private static final BigDecimal T = new BigDecimal("1000000000000");

    private MoneyParser() {
    }

    /** 読み取れなければ null。 */
    public static BigDecimal parseDecimal(String text) {
        if (text == null) return null;

        String s = text
            .replace(",", "")
            .replace("$", "")
            .replace("＄", "")
            .replaceAll("\s+", "")
            .trim();
        if (s.isEmpty()) return null;

        BigDecimal multiplier = BigDecimal.ONE;
        char last = Character.toUpperCase(s.charAt(s.length() - 1));
        switch (last) {
            case 'K' -> multiplier = K;
            case 'M' -> multiplier = M;
            case 'B' -> multiplier = B;
            case 'T' -> multiplier = T;
            default -> {
            }
        }
        if (multiplier.compareTo(BigDecimal.ONE) != 0) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.isEmpty()) return null;

        try {
            BigDecimal value = new BigDecimal(s).multiply(multiplier);
            if (value.compareTo(BigDecimal.ZERO) < 0) return null;
            return value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 互換用 double 版。読み取れなければ null。 */
    public static Double parse(String text) {
        BigDecimal d = parseDecimal(text);
        return d == null ? null : d.doubleValue();
    }

    /** 数量を解析する。読み取れない、または 1 未満なら 1。 */
    public static int parseQuantity(String text) {
        if (text == null) return 1;
        String s = text.replace(",", "").replaceAll("\s+", "").trim();
        if (s.isEmpty()) return 1;
        try {
            long value = Long.parseLong(s);
            return (int) Math.max(1, Math.min(Integer.MAX_VALUE, value));
        } catch (NumberFormatException e) {
            return 1;
        }
    }
}
