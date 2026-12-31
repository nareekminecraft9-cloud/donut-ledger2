package io.github.donutledger;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatTransactionParser {
    private static final Pattern COLOR_CODE = Pattern.compile("§[0-9a-fk-orA-FK-OR]");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern MONEY_TOKEN = Pattern.compile(
        "\\$\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([KMBkmb])?"
    );

    // 英語: You bought 1 Ender Pearl for $ 2.5K
    private static final List<Pattern> EN_AH_BUY = List.of(
        Pattern.compile("^You bought (\\d+)\\s+(.+?)\\s+for\\s+\\$\\s*([0-9.,]+\\s*[KMBkmb]?)$", Pattern.CASE_INSENSITIVE)
    );

    // 英語: Kuala0 bought your Ender Pearl for $ 87
    private static final List<Pattern> EN_AH_SELL = List.of(
        Pattern.compile("^(.+?)\\s+bought your\\s+(.+?)\\s+for\\s+\\$\\s*([0-9.,]+\\s*[KMBkmb]?)$", Pattern.CASE_INSENSITIVE)
    );

    // 日本語: 0000lwwwq があなたの Ender Pearl を $ 537.6 で購入しました
    private static final List<Pattern> JA_AH_SELL = List.of(
        Pattern.compile("^.+?\\s*があなたの\\s*(.+?)\\s*を\\s*\\$\\s*([0-9.,]+\\s*[KMBkmb]?)\\s*で購入しました$")
    );

    // 日本語: 1 個の Copper Shovel を $ 5.1K で購入しました
    private static final List<Pattern> JA_AH_BUY_QTY = List.of(
        Pattern.compile("^(\\d+)\\s*個の?\\s*(.+?)\\s*を\\s*\\$\\s*([0-9.,]+\\s*[KMBkmb]?)\\s*で購入しました$")
    );

    // 日本語: 1 個の Copper Shovel を $ 1 で出品しました (税 +$ 1)
    private static final List<Pattern> JA_AH_LIST = List.of(
        Pattern.compile("^(\\d+)\\s*個の?\\s*(.+?)\\s*を\\s*\\$\\s*([0-9.,]+\\s*[KMBkmb]?)\\s*で出品しました(?:\\s*[（(][^）)]*[）)])?$")
    );

    public ChatTransactionParser() {
    }

    public ChatTransactionParser(LedgerConfig config) {
    }

    public Transaction parse(String rawMessage, long timestamp) {
        if (rawMessage == null || rawMessage.isBlank()) {
            return null;
        }

        String cleaned = normalize(rawMessage);

        Transaction tx;
        tx = matchBuy(cleaned, timestamp, rawMessage, EN_AH_BUY);
        if (tx != null) return tx;

        tx = matchBuy(cleaned, timestamp, rawMessage, JA_AH_BUY_QTY);
        if (tx != null) return tx;

        tx = matchSell(cleaned, timestamp, rawMessage, EN_AH_SELL);
        if (tx != null) return tx;

        tx = matchSell(cleaned, timestamp, rawMessage, JA_AH_SELL);
        if (tx != null) return tx;

        tx = matchListing(cleaned, timestamp, rawMessage, JA_AH_LIST);
        if (tx != null) return tx;

        return null;
    }

    private static String normalize(String raw) {
        String s = COLOR_CODE.matcher(raw).replaceAll("");
        s = s.replace('\u00A0', ' ').replace(' ', ' ');
        s = MULTI_SPACE.matcher(s).replaceAll(" ").trim();
        return s;
    }

    private static Transaction matchBuy(String cleaned, long timestamp, String raw, List<Pattern> patterns) {
        for (Pattern p : patterns) {
            Matcher m = p.matcher(cleaned);
            if (m.matches()) {
                int qty = parseIntSafe(m.group(1), 1);
                String item = m.group(2).trim();
                double total = parseMoney(m.group(3));
                double unit = qty > 0 ? total / qty : total;
                return new Transaction(timestamp, TransactionType.AH_BUY, item, qty, unit, total, raw);
            }
        }
        return null;
    }

    private static Transaction matchSell(String cleaned, long timestamp, String raw, List<Pattern> patterns) {
        for (Pattern p : patterns) {
            Matcher m = p.matcher(cleaned);
            if (m.matches()) {
                String item = m.group(1).trim();
                double total = parseMoney(m.group(2));
                int qty = 1;
                return new Transaction(timestamp, TransactionType.AH_SELL, item, qty, total, total, raw);
            }
        }
        return null;
    }

    private static Transaction matchListing(String cleaned, long timestamp, String raw, List<Pattern> patterns) {
        for (Pattern p : patterns) {
            Matcher m = p.matcher(cleaned);
            if (m.matches()) {
                int qty = parseIntSafe(m.group(1), 1);
                String item = m.group(2).trim();
                double total = parseMoney(m.group(3));
                double unit = qty > 0 ? total / qty : total;
                return new Transaction(timestamp, TransactionType.ORDER_PLACED, item, qty, unit, total, raw);
            }
        }
        return null;
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s.replace(",", "").trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static double parseMoney(String token) {
        if (token == null) return 0.0;
        String t = token.replace("$", "").replace(",", "").trim().toUpperCase(Locale.ROOT);
        double mult = 1.0;
        if (t.endsWith("K")) {
            mult = 1_000.0;
            t = t.substring(0, t.length() - 1).trim();
        } else if (t.endsWith("M")) {
            mult = 1_000_000.0;
            t = t.substring(0, t.length() - 1).trim();
        } else if (t.endsWith("B")) {
            mult = 1_000_000_000.0;
            t = t.substring(0, t.length() - 1).trim();
        }
        try {
            return Double.parseDouble(t) * mult;
        } catch (Exception e) {
            Matcher m = MONEY_TOKEN.matcher(token);
            if (m.find()) {
                try {
                    double base = Double.parseDouble(m.group(1).replace(",", ""));
                    String suf = m.group(2);
                    if (suf != null) {
                        switch (suf.toUpperCase(Locale.ROOT)) {
                            case "K" -> base *= 1_000.0;
                            case "M" -> base *= 1_000_000.0;
                            case "B" -> base *= 1_000_000_000.0;
                            default -> { }
                        }
                    }
                    return base;
                } catch (Exception ignored) {
                }
            }
            return 0.0;
        }
    }
}
