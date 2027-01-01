package io.github.donutledger;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatTransactionParser {
    private static final Pattern COLOR_CODE = Pattern.compile("§[0-9a-fk-orA-FK-OR]");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern MONEY_TOKEN = Pattern.compile(
        "\\$\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([KMBTkmbt])?"
    );

    // 英語: You bought 1 Ender Pearl for $ 2.5K
    private static final List<Pattern> EN_AH_BUY = List.of(
        Pattern.compile("^You bought (\\d+)\\s+(.+?)\\s+for\\s+\\$\\s*([0-9.,]+\\s*[KMBTkmbt]?)$", Pattern.CASE_INSENSITIVE)
    );

    // 英語: Kuala0 bought your Ender Pearl for $ 87
    private static final List<Pattern> EN_AH_SELL = List.of(
        Pattern.compile("^(.+?)\\s+bought your\\s+(.+?)\\s+for\\s+\\$\\s*([0-9.,]+\\s*[KMBTkmbt]?)$", Pattern.CASE_INSENSITIVE)
    );

    // 日本語: 0000lwwwq があなたの Ender Pearl を $ 537.6 で購入しました
    private static final List<Pattern> JA_AH_SELL = List.of(
        Pattern.compile("^.+?\\s*があなたの\\s*(.+?)\\s*を\\s*\\$\\s*([0-9.,]+\\s*[KMBTkmbt]?)\\s*で購入しました$")
    );

    // 日本語: 1 個の Copper Shovel を $ 5.1K で購入しました
    private static final List<Pattern> JA_AH_BUY_QTY = List.of(
        Pattern.compile("^(\\d+)\\s*個の?\\s*(.+?)\\s*を\\s*\\$\\s*([0-9.,]+\\s*[KMBTkmbt]?)\\s*で購入しました$")
    );

    // 日本語: 1 個の Copper Shovel を $ 1 で出品しました (税 +$ 1)
    private static final List<Pattern> JA_AH_LIST = List.of(
        Pattern.compile("^(\\d+)\\s*個の?\\s*(.+?)\\s*を\\s*\\$\\s*([0-9.,]+\\s*[KMBTkmbt]?)\\s*で出品しました(?:\\s*[（(][^）)]*[）)])?$")
    );

    private final List<ConfiguredPattern> configuredPatterns = new ArrayList<>();

    private record ConfiguredPattern(TransactionType type, Pattern pattern) {
    }

    public ChatTransactionParser() {
        this(new LedgerConfig());
    }

    public ChatTransactionParser(LedgerConfig config) {
        if (config == null || config.patterns == null) return;
        for (LedgerConfig.PatternDef definition : config.patterns) {
            if (definition == null || definition.type == null || definition.regex == null
                || definition.regex.isBlank()) {
                continue;
            }
            try {
                configuredPatterns.add(new ConfiguredPattern(
                    definition.type,
                    Pattern.compile(definition.regex)
                ));
            } catch (RuntimeException e) {
                DonutLedgerClient.LOG.warn("無効な取引パターンをスキップしました: {}", definition.regex, e);
            }
        }
    }

    public Transaction parse(String rawMessage, long timestamp) {
        if (rawMessage == null || rawMessage.isBlank()) {
            return null;
        }

        String cleaned = normalize(rawMessage);

        Transaction configured = matchConfigured(cleaned, timestamp, rawMessage);
        if (configured != null) return configured;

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


    private Transaction matchConfigured(String cleaned, long timestamp, String raw) {
        for (ConfiguredPattern configured : configuredPatterns) {
            Matcher matcher = configured.pattern().matcher(cleaned);
            if (!matcher.matches()) continue;

            String item = namedGroup(matcher, "item");
            if (item == null || item.isBlank()) continue;
            int qty = parseIntSafe(namedGroup(matcher, "qty"), 1);
            qty = Math.max(1, qty);
            Double totalValue = parseOptionalMoney(namedGroup(matcher, "total"));
            Double unitValue = parseOptionalMoney(namedGroup(matcher, "unit"));
            double total = totalValue != null ? totalValue
                : (unitValue != null ? unitValue * qty
                    : (configured.type() == TransactionType.ORDER_BUY_COMPLETE ? 0.0 : Double.NaN));
            if (!Double.isFinite(total) || total < 0) continue;
            double unit = unitValue != null ? unitValue : total / qty;
            TransactionType type = configured.type();
            if (type == TransactionType.ORDER_PLACED && totalValue == null && unitValue != null) {
                total = unitValue * qty;
            }
            return new Transaction(timestamp, type, item.trim(), qty, unit, total, raw);
        }
        return null;
    }

    private static String namedGroup(Matcher matcher, String name) {
        try {
            return matcher.group(name);
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            return null;
        }
    }

    private static Double parseOptionalMoney(String value) {
        if (value == null || value.isBlank()) return null;
        return parseMoney(value);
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
                String item;
                String money;
                if (patterns == EN_AH_SELL) {
                    item = m.group(2).trim();
                    money = m.group(3);
                } else {
                    item = m.group(1).trim();
                    money = m.group(2);
                }
                double total = parseMoney(money);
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
        } else if (t.endsWith("T")) {
            mult = 1_000_000_000_000.0;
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
                            case "T" -> base *= 1_000_000_000_000.0;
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
