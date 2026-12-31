package io.github.donutledger;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class OrderScreenHook {
    private static final Pattern COLOR_CODE = Pattern.compile("§[0-9a-fk-orA-FK-OR]");
    private static final Pattern TAX_PATTERN = Pattern.compile("税\\s*\\+?\\$?\\s*([0-9.,]+\\s*[KMBkmb]?)");
    private static final Pattern MONEY_PATTERN = Pattern.compile("\\$?\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([KMBkmb])?");

    private static OrderDraft pendingDraft = null;
    private static long pendingAtMs = 0L;
    private static String lastRecordedKey = "";
    private static long lastRecordedAtMs = 0L;

    public record OrderDraft(String item, int qty, double unitPrice, double total, double tax) {}

    private OrderScreenHook() {}

    public static OrderDraft parseConfirmScreen(List<String> lines) {
        if (lines == null || lines.isEmpty()) return null;

        String item = null;
        int qty = 1;
        double unit = 0.0;
        double total = 0.0;
        double tax = 0.0;
        boolean hasOrderConfirmSignal = false;

        for (String raw : lines) {
            if (raw == null) continue;
            String s = COLOR_CODE.matcher(raw).replaceAll("")
                .replace('\u00A0', ' ')
                .replace(' ', ' ')
                .trim();
            if (s.isEmpty()) continue;

            if (s.contains("注文を作成") || s.contains("合計")) {
                hasOrderConfirmSignal = true;
            }

            if (s.startsWith("アイテム")) {
                item = s.replaceFirst("^アイテム\\s*[:：]\\s*", "").trim();
            } else if (s.startsWith("数量")) {
                qty = parseIntSafe(s.replaceAll("[^0-9]", ""), 1);
            } else if (s.startsWith("価格")) {
                unit = parseMoney(s);
            } else if (s.startsWith("合計")) {
                total = parseMoney(s);
                Matcher tm = TAX_PATTERN.matcher(s);
                if (tm.find()) {
                    tax = parseMoney(tm.group(1));
                }
            }
        }

        if (!hasOrderConfirmSignal || item == null || item.isEmpty()) {
            return null;
        }
        if (total <= 0.0 && unit > 0.0) {
            total = unit * Math.max(1, qty);
        }
        return new OrderDraft(item, Math.max(1, qty), unit, total, tax);
    }

    public static void captureFromScreenLines(List<String> lines) {
        OrderDraft draft = parseConfirmScreen(lines);
        if (draft != null) {
            pendingDraft = draft;
            pendingAtMs = System.currentTimeMillis();
        }
    }

    public static boolean recordPendingOrderIfAny() {
        if (pendingDraft == null) return false;
        long now = System.currentTimeMillis();
        if (now - pendingAtMs > 30_000L) {
            pendingDraft = null;
            return false;
        }

        OrderDraft draft = pendingDraft;
        pendingDraft = null;

        String dedupKey = draft.item + "|" + draft.qty + "|" + Math.round(draft.total * 100.0);
        if (dedupKey.equals(lastRecordedKey) && (now - lastRecordedAtMs) < 5_000L) {
            return false;
        }

        if (appendToStore(draft, now)) {
            lastRecordedKey = dedupKey;
            lastRecordedAtMs = now;
            return true;
        }
        return false;
    }

    public static void clearPending() {
        pendingDraft = null;
    }

    private static boolean appendToStore(OrderDraft draft, long timestamp) {
        LedgerStore store = DonutLedgerClient.store();
        if (store == null) return false;

        double unit = draft.unitPrice() > 0 ? draft.unitPrice() : (draft.total() / Math.max(1, draft.qty()));
        String raw = "ORDER_SCREEN: " + draft.item() + " x" + draft.qty() + " total=" + draft.total() + " tax=" + draft.tax();

        Transaction tx = createTransaction(timestamp, draft.item(), draft.qty(), unit, draft.total(), raw);
        if (tx == null) return false;

        for (String methodName : List.of("add", "append", "record", "insert")) {
            try {
                Method m = store.getClass().getMethod(methodName, Transaction.class);
                m.invoke(store, tx);
                return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private static Transaction createTransaction(
        long timestamp,
        String item,
        int qty,
        double unit,
        double total,
        String raw
    ) {
        Object orderType = resolveOrderType();
        for (Constructor<?> c : Transaction.class.getConstructors()) {
            Class<?>[] params = c.getParameterTypes();
            try {
                if (params.length == 7
                    && params[0] == long.class
                    && params[3] == int.class
                    && params[4] == double.class
                    && params[5] == double.class
                    && params[6] == String.class) {
                    return (Transaction) c.newInstance(timestamp, orderType, item, qty, unit, total, raw);
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static Object resolveOrderType() {
        try {
            Class<?> enumClass = Class.forName("io.github.donutledger.TransactionType");
            for (Object constant : enumClass.getEnumConstants()) {
                String name = constant.toString().toUpperCase(Locale.ROOT);
                if (name.contains("ORDER")) {
                    return constant;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static int parseIntSafe(String digits, int fallback) {
        if (digits == null || digits.isEmpty()) return fallback;
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static double parseMoney(String text) {
        if (text == null || text.isEmpty()) return 0.0;
        Matcher m = MONEY_PATTERN.matcher(text.replace(",", ""));
        if (!m.find()) return 0.0;
        try {
            double val = Double.parseDouble(m.group(1));
            String suf = m.group(2);
            if (suf != null) {
                switch (suf.toUpperCase(Locale.ROOT)) {
                    case "K" -> val *= 1_000.0;
                    case "M" -> val *= 1_000_000.0;
                    case "B" -> val *= 1_000_000_000.0;
                    default -> {}
                }
            }
            return val;
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }
}
