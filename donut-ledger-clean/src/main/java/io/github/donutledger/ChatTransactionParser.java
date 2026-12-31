package io.github.donutledger;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** チャットの1行から、取引を読み取る。 */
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
                DonutLedgerClient.LOG.error("パターンが不正です(無視します): {}", def.regex, e);
            }
        }
    }

    /** 取引として読み取れなければ null。 */
    public Transaction parse(String text, long now) {
        if (text == null || text.isBlank()) return null;

        for (Compiled c : compiled) {
            Matcher m = c.pattern().matcher(text);
            if (!m.find()) continue;

            int quantity = MoneyParser.parseQuantity(group(m, "qty"));
            Double unit = MoneyParser.parse(group(m, "unit"));
            Double total = MoneyParser.parse(group(m, "total"));

            if (total == null && unit != null) total = unit * quantity;
            if (unit == null && total != null) unit = total / quantity;
            if (total == null) continue; // 金額が読み取れないものは、記録しない

            return new Transaction(now, c.type(), cleanItem(group(m, "item")), quantity, unit, total, text);
        }
        return null;
    }

    private static String group(Matcher m, String name) {
        try {
            return m.group(name);
        } catch (IllegalArgumentException e) {
            return null; // パターンに、そのグループが無い
        }
    }

    private static String cleanItem(String item) {
        if (item == null) return "不明";
        String s = item.replaceAll("\\s+", " ").trim();
        s = s.replaceAll("^[\"'\\[(]+|[\"'\\])!.,:;]+$", "").trim();
        return s.isEmpty() ? "不明" : s;
    }
}
