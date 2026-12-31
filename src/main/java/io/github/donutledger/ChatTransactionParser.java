package io.github.donutledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** チャットの1行から取引を読み取る。 */
public final class ChatTransactionParser {
    private record Compiled(TransactionType type, Pattern pattern) {
    }

    private final List<Compiled> compiled = new ArrayList<>();

    public ChatTransactionParser(LedgerConfig config) {
        for (LedgerConfig.PatternDef def : config.patterns) {
            if (def == null || def.type == null || def.regex == null) continue;
            try {
                compiled.add(new Compiled(def.type, Pattern.compile(def.regex)));
            } catch (PatternSyntaxException e) {
                DonutLedgerClient.LOG.error("正規表現が不正です: {}", def.regex, e);
            }
        }
    }

    public static String stripColors(String text) {
        if (text == null) return "";
        return text.replaceAll("§[0-9a-fk-orA-FK-OR]", "").trim();
    }

    private static boolean shouldIgnore(String clean) {
        return clean.isEmpty()
            || clean.equals("アイテムを受け取りました")
            || clean.contains("有効な数値ではありません")
            || clean.endsWith("がゲームに参加しました")
            || clean.endsWith("がゲームから退出しました");
    }

    public Transaction parse(String rawText, long now) {
        String text = stripColors(rawText);
        if (shouldIgnore(text)) return null;

        for (Compiled c : compiled) {
            Matcher m = c.pattern().matcher(text);
            if (!m.find()) continue;

            int qty = MoneyParser.parseQuantity(group(m, "qty"));
            BigDecimal unit = MoneyParser.parseDecimal(group(m, "unit"));
            BigDecimal total = MoneyParser.parseDecimal(group(m, "total"));
            BigDecimal tax = MoneyParser.parseDecimal(group(m, "tax"));
            String player = group(m, "player");
            String item = group(m, "item");

            if (c.type().sign != 0 && c.type() != TransactionType.ORDER_DELIVERY_RECEIVED) {
                if (total == null && unit != null) total = unit.multiply(BigDecimal.valueOf(qty));
                if (total == null) continue;
            }

            if (total == null) total = unit != null ? unit.multiply(BigDecimal.valueOf(qty)) : BigDecimal.ZERO;
            if (unit == null) {
                unit = qty > 0 && total.compareTo(BigDecimal.ZERO) > 0
                    ? total.divide(BigDecimal.valueOf(qty), 4, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            }
            if (tax == null) tax = BigDecimal.ZERO;

            return new Transaction(now, c.type(), item, qty, unit.doubleValue(), total.doubleValue(), tax.doubleValue(), player, text);
        }
        return null;
    }

    private static String group(Matcher m, String name) {
        try {
            return m.group(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
