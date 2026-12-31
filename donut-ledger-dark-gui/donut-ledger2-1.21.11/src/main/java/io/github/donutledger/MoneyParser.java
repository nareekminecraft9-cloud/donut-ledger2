package io.github.donutledger;

/** "1,500"、"1.5K"、"2M" のような、金額の文字列を、数値にする。 */
public final class MoneyParser {
    private MoneyParser() {
    }

    /** 読み取れなければ null。 */
    public static Double parse(String text) {
        if (text == null) return null;

        String s = text.replace(",", "").replace("$", "").replace(" ", "").trim();
        if (s.isEmpty()) return null;

        double multiplier = 1;
        char last = Character.toUpperCase(s.charAt(s.length() - 1));
        switch (last) {
            case 'K' -> multiplier = 1e3;
            case 'M' -> multiplier = 1e6;
            case 'B' -> multiplier = 1e9;
            case 'T' -> multiplier = 1e12;
            default -> {
            }
        }
        if (multiplier != 1) s = s.substring(0, s.length() - 1);

        try {
            double value = Double.parseDouble(s) * multiplier;
            return Double.isFinite(value) && value >= 0 ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 個数。読み取れない、または 1 未満なら 1。 */
    public static int parseQuantity(String text) {
        if (text == null) return 1;
        try {
            long value = Long.parseLong(text.replace(",", "").trim());
            return (int) Math.max(1, Math.min(Integer.MAX_VALUE, value));
        } catch (NumberFormatException e) {
            return 1;
        }
    }
}
