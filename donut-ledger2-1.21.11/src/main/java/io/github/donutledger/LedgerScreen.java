package io.github.donutledger;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class LedgerScreen extends Screen {
    private enum Tab {
        DASHBOARD("Dashboard"),
        FIFO("FIFO在庫"),
        ORDERS("注文"),
        HISTORY("履歴"),
        SETTINGS("設定");

        final String label;
        Tab(String label) { this.label = label; }
    }

    private enum Period {
        ALL("全期間", 0L),
        H24("24時間", 24L * 60L * 60L * 1000L),
        D7("7日間", 7L * 24L * 60L * 60L * 1000L);

        final String label;
        final long millis;
        Period(String label, long millis) {
            this.label = label;
            this.millis = millis;
        }
        Period next() {
            Period[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    private static final int COL_BG = 0xEE0B101B;
    private static final int COL_SIDEBAR = 0xFF0F1624;
    private static final int COL_CARD = 0xFF151E2E;
    private static final int COL_BORDER = 0xFF253248;
    private static final int COL_ACCENT = 0xFF22C55E;
    private static final int COL_LOSS = 0xFFEF4444;
    private static final int COL_TEXT = 0xFFE5ECF5;
    private static final int COL_MUTED = 0xFF8FA1B8;

    private Tab currentTab = Tab.DASHBOARD;
    private Period period = Period.ALL;
    private int scrollOffset = 0;

    private List<TxRow> rows = new ArrayList<>();
    private int rawStoreCount = 0;
    private String storeSource = "none";
    private int lastKnownCount = -1;
    private long lastKnownMaxTs = Long.MIN_VALUE;
    private long lastKnownRevision = Long.MIN_VALUE;

    private double totalIncome = 0;
    private double totalExpense = 0;
    private double realizedProfit = 0;
    private int winCount = 0;
    private int lossCount = 0;
    private double inventoryCost = 0;
    private int inventoryQty = 0;
    private int openOrders = 0;
    private String statusBanner = "";

    public LedgerScreen() {
        super(Text.literal("DonutLedger"));
    }

    public LedgerScreen(Screen parent) {
        this();
    }

    public LedgerScreen(LedgerStore store) {
        this();
    }

    public LedgerScreen(Screen parent, LedgerStore store) {
        this();
    }

    public LedgerScreen(LedgerStore store, LedgerConfig config) {
        this();
    }

    public LedgerScreen(Screen parent, LedgerStore store, LedgerConfig config) {
        this();
    }

    @Override
    protected void init() {
        clearChildren();
        refreshData();

        int sidebarW = 116;
        int y = 42;
        for (Tab t : Tab.values()) {
            boolean active = t == currentTab;
            addDrawableChild(ButtonWidget.builder(
                Text.literal((active ? "▸ " : "") + t.label),
                b -> {
                    currentTab = t;
                    scrollOffset = 0;
                    init();
                }
            ).dimensions(10, y, sidebarW - 20, 20).build());
            y += 24;
        }

        int topY = 10;
        int rightStart = width - 252;
        addDrawableChild(ButtonWidget.builder(
            Text.literal("期間: " + period.label),
            b -> {
                period = period.next();
                scrollOffset = 0;
                init();
            }
        ).dimensions(rightStart, topY, 82, 20).build());

        addDrawableChild(ButtonWidget.builder(
            Text.literal("更新"),
            b -> {
                DonutLedgerClient.reload();
                refreshData();
                statusBanner = "再読み込み: store=" + rawStoreCount + " / 表示=" + rows.size();
            }
        ).dimensions(rightStart + 86, topY, 46, 20).build());

        addDrawableChild(ButtonWidget.builder(
            Text.literal("Undo"),
            b -> {
                if (invokeStoreUndo()) {
                    refreshData();
                    statusBanner = "直近1件を取り消しました";
                } else {
                    statusBanner = "Undo対象がありません";
                }
            }
        ).dimensions(rightStart + 136, topY, 46, 20).build());

        addDrawableChild(ButtonWidget.builder(
            Text.literal("閉じる"),
            b -> close()
        ).dimensions(rightStart + 186, topY, 56, 20).build());

        if (currentTab == Tab.SETTINGS) {
            int sx = sidebarW + 18;
            int sy = 76;
            boolean dbg = isDebugEnabled();
            addDrawableChild(ButtonWidget.builder(
                Text.literal("未一致デバッグ: " + (dbg ? "ON" : "OFF")),
                b -> {
                    DonutLedgerClient.setDebug(!dbg);
                    statusBanner = "デバッグ表示を " + (!dbg ? "ON" : "OFF") + " に変更";
                    init();
                }
            ).dimensions(sx, sy, 180, 20).build());

            addDrawableChild(ButtonWidget.builder(
                Text.literal("CSVエクスポート"),
                b -> statusBanner = invokeExportCsv()
            ).dimensions(sx + 190, sy, 150, 20).build());
        }
    }

    @Override
    public void tick() {
        super.tick();
        LedgerStore store = DonutLedgerClient.store();
        if (store == null) return;
        long revision = store.revision();
        if (revision != lastKnownRevision) {
            refreshData();
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount > 0 && scrollOffset > 0) {
            scrollOffset--;
            return true;
        }
        if (verticalAmount < 0) {
            scrollOffset++;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, COL_BG);

        int sidebarW = 116;
        ctx.fill(0, 0, sidebarW, height, COL_SIDEBAR);
        ctx.fill(sidebarW, 0, sidebarW + 1, height, COL_BORDER);
        ctx.fill(0, 34, width, 35, COL_BORDER);

        ctx.drawTextWithShadow(textRenderer, Text.literal("DonutLedger"), 12, 14, COL_ACCENT);
        String diag = statusBanner.isEmpty()
            ? ("src=" + storeSource + " raw=" + rawStoreCount + " view=" + rows.size())
            : statusBanner;
        ctx.drawTextWithShadow(textRenderer, Text.literal(diag), sidebarW + 12, 15, COL_MUTED);

        int contentX = sidebarW + 12;
        int contentY = 44;
        int contentW = width - contentX - 12;
        int contentH = height - contentY - 10;

        switch (currentTab) {
            case DASHBOARD -> renderDashboard(ctx, contentX, contentY, contentW, contentH, mouseX, mouseY);
            case FIFO -> renderFifoTab(ctx, contentX, contentY, contentW, contentH);
            case ORDERS -> renderOrdersTab(ctx, contentX, contentY, contentW, contentH);
            case HISTORY -> renderHistoryTab(ctx, contentX, contentY, contentW, contentH);
            case SETTINGS -> renderSettingsTab(ctx, contentX, contentY, contentW, contentH);
        }

        super.render(ctx, mouseX, mouseY, delta);
    }

    private void renderDashboard(DrawContext ctx, int x, int y, int w, int h, int mouseX, int mouseY) {
        int gap = 8;
        int cardW = (w - gap * 3) / 4;
        int cardH = 44;

        double winRate = (winCount + lossCount) > 0 ? (winCount * 100.0 / (winCount + lossCount)) : 0.0;
        drawKpiCard(ctx, x, y, cardW, cardH, "Total Trades", String.valueOf(rows.size()), COL_TEXT);
        drawKpiCard(ctx, x + (cardW + gap), y, cardW, cardH, "Win Rate", String.format(Locale.ROOT, "%.1f%%", winRate), COL_ACCENT);
        drawKpiCard(ctx, x + (cardW + gap) * 2, y, cardW, cardH, "Net P&L", formatMoney(realizedProfit), realizedProfit >= 0 ? COL_ACCENT : COL_LOSS);
        drawKpiCard(ctx, x + (cardW + gap) * 3, y, cardW, cardH, "FIFO Stock", inventoryQty + " (" + formatMoney(inventoryCost) + ")", COL_TEXT);

        int midY = y + cardH + gap;
        int chartH = Math.max(84, (h - cardH - gap * 2) / 2);
        int donutW = Math.min(150, Math.max(110, w / 4));
        int curveW = w - donutW - gap;

        drawCard(ctx, x, midY, curveW, chartH);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Equity Curve"), x + 8, midY + 6, COL_TEXT);
        drawEquityCurve(ctx, x + 8, midY + 20, curveW - 16, chartH - 28, mouseX, mouseY);

        int donutX = x + curveW + gap;
        drawCard(ctx, donutX, midY, donutW, chartH);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Wins / Losses"), donutX + 8, midY + 6, COL_TEXT);
        drawDonutSummary(ctx, donutX + 8, midY + 18, donutW - 16, chartH - 24);

        int tblY = midY + chartH + gap;
        int tblH = Math.max(60, y + h - tblY);
        drawCard(ctx, x, tblY, w, tblH);
        drawTradeTable(ctx, x + 8, tblY + 6, w - 16, tblH - 12, rows);
    }

    private void renderFifoTab(DrawContext ctx, int x, int y, int w, int h) {
        drawCard(ctx, x, y, w, h);
        ctx.drawTextWithShadow(textRenderer, Text.literal("FIFO 在庫サマリー: " + inventoryQty + "個 / 原価 " + formatMoney(inventoryCost)), x + 10, y + 10, COL_TEXT);
        List<TxRow> buys = rows.stream().filter(r -> r.kind == Kind.BUY).toList();
        drawTradeTable(ctx, x + 10, y + 28, w - 20, h - 38, buys);
    }

    private void renderOrdersTab(DrawContext ctx, int x, int y, int w, int h) {
        drawCard(ctx, x, y, w, h);
        ctx.drawTextWithShadow(textRenderer, Text.literal("注文（件数: " + openOrders + "件）"), x + 10, y + 10, COL_TEXT);
        List<TxRow> orders = rows.stream().filter(r -> r.kind == Kind.ORDER).toList();
        drawTradeTable(ctx, x + 10, y + 28, w - 20, h - 38, orders);
    }

    private void renderHistoryTab(DrawContext ctx, int x, int y, int w, int h) {
        drawCard(ctx, x, y, w, h);
        ctx.drawTextWithShadow(textRenderer, Text.literal("取引履歴 (" + rows.size() + "件)"), x + 10, y + 10, COL_TEXT);
        drawTradeTable(ctx, x + 10, y + 28, w - 20, h - 38, rows);
    }

    private void renderSettingsTab(DrawContext ctx, int x, int y, int w, int h) {
        drawCard(ctx, x, y, w, h);
        ctx.drawTextWithShadow(textRenderer, Text.literal("設定・エクスポート"), x + 10, y + 10, COL_TEXT);
        ctx.drawTextWithShadow(textRenderer, Text.literal("保存先: config/donutledger/transactions.json"), x + 10, y + 66, COL_MUTED);
        ctx.drawTextWithShadow(textRenderer, Text.literal("取得元: " + storeSource + " (raw=" + rawStoreCount + ")"), x + 10, y + 84, COL_MUTED);
        ctx.drawTextWithShadow(textRenderer, Text.literal("収入合計: " + formatMoney(totalIncome) + " / 支出合計: " + formatMoney(totalExpense)), x + 10, y + 102, COL_MUTED);
    }

    private void drawKpiCard(DrawContext ctx, int x, int y, int w, int h, String title, String val, int valColor) {
        drawCard(ctx, x, y, w, h);
        ctx.drawTextWithShadow(textRenderer, Text.literal(title), x + 8, y + 7, COL_MUTED);
        ctx.drawTextWithShadow(textRenderer, Text.literal(val), x + 8, y + 22, valColor);
    }

    private void drawCard(DrawContext ctx, int x, int y, int w, int h) {
        ctx.fill(x, y, x + w, y + h, COL_CARD);
        ctx.fill(x, y, x + w, y + 1, COL_BORDER);
        ctx.fill(x, y + h - 1, x + w, y + h, COL_BORDER);
        ctx.fill(x, y, x + 1, y + h, COL_BORDER);
        ctx.fill(x + w - 1, y, x + w, y + h, COL_BORDER);
    }

    private void drawEquityCurve(DrawContext ctx, int x, int y, int w, int h, int mouseX, int mouseY) {
        if (w <= 10 || h <= 10) return;
        ctx.fill(x, y + h - 1, x + w, y + h, COL_BORDER);

        if (rows.isEmpty()) {
            ctx.drawTextWithShadow(textRenderer, Text.literal("データなし"), x + 8, y + h / 2 - 4, COL_MUTED);
            return;
        }

        List<TxRow> asc = new ArrayList<>(rows);
        asc.sort(Comparator.comparingLong(r -> r.timestamp));

        double[] cum = new double[asc.size()];
        double running = 0, minV = 0, maxV = 0;
        for (int i = 0; i < asc.size(); i++) {
            running += asc.get(i).signedAmount;
            cum[i] = running;
            if (running < minV) minV = running;
            if (running > maxV) maxV = running;
        }
        double span = Math.max(1.0, maxV - minV);

        int prevX = -1, prevY = -1;
        for (int i = 0; i < cum.length; i++) {
            int px = x + (cum.length == 1 ? w / 2 : (int) ((i / (double) (cum.length - 1)) * (w - 1)));
            double norm = (cum[i] - minV) / span;
            int py = y + h - 2 - (int) (norm * (h - 6));

            int fillTop = Math.min(py, y + h - 2);
            if (y + h - 2 > fillTop) {
                ctx.fill(px, fillTop, px + 2, y + h - 1, 0x3322C55E);
            }
            ctx.fill(px - 1, py - 1, px + 2, py + 2, COL_ACCENT);
            if (prevX >= 0) {
                drawLine(ctx, prevX, prevY, px, py, COL_ACCENT);
            }
            prevX = px;
            prevY = py;

            if (Math.abs(mouseX - px) <= 4 && mouseY >= y && mouseY <= y + h) {
                ctx.drawTooltip(textRenderer, List.of(
                    Text.literal(asc.get(i).item + ": " + formatMoney(cum[i]))
                ), mouseX, mouseY);
            }
        }
    }

    private void drawLine(DrawContext ctx, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        if (steps == 0) {
            ctx.fill(x0, y0, x0 + 1, y0 + 1, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            int px = x0 + (x1 - x0) * i / steps;
            int py = y0 + (y1 - y0) * i / steps;
            ctx.fill(px, py, px + 2, py + 2, color);
        }
    }

    private void drawDonutSummary(DrawContext ctx, int x, int y, int w, int h) {
        int total = winCount + lossCount;
        int winPct = total > 0 ? (winCount * 100 / total) : 0;
        int lossPct = total > 0 ? (100 - winPct) : 0;

        int barW = Math.max(10, w - 12);
        int winW = total > 0 ? (barW * winCount / total) : 0;
        ctx.fill(x + 6, y + 14, x + 6 + barW, y + 26, COL_LOSS);
        if (winW > 0) {
            ctx.fill(x + 6, y + 14, x + 6 + winW, y + 26, COL_ACCENT);
        }
        ctx.drawTextWithShadow(textRenderer, Text.literal("Wins " + winPct + "% (" + winCount + ")"), x + 6, y + 34, COL_ACCENT);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Loss " + lossPct + "% (" + lossCount + ")"), x + 6, y + 48, COL_LOSS);
    }

    private void drawTradeTable(DrawContext ctx, int x, int y, int w, int h, List<TxRow> list) {
        int rowH = 14;
        ctx.drawTextWithShadow(textRenderer, Text.literal("Type"), x, y, COL_MUTED);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Item"), x + 84, y, COL_MUTED);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Qty"), x + Math.max(160, w - 150), y, COL_MUTED);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Amount"), x + Math.max(200, w - 95), y, COL_MUTED);
        ctx.fill(x, y + 11, x + w, y + 12, COL_BORDER);

        int maxRows = Math.max(1, (h - 16) / rowH);
        int start = Math.min(scrollOffset, Math.max(0, list.size() - maxRows));
        int drawY = y + 15;

        for (int i = start; i < Math.min(list.size(), start + maxRows); i++) {
            TxRow r = list.get(i);
            int amtColor = r.signedAmount >= 0 ? COL_ACCENT : COL_LOSS;
            ctx.drawTextWithShadow(textRenderer, Text.literal(r.typeLabel), x, drawY, COL_TEXT);
            ctx.drawTextWithShadow(textRenderer, Text.literal(trimText(r.item, 26)), x + 84, drawY, COL_TEXT);
            ctx.drawTextWithShadow(textRenderer, Text.literal(String.valueOf(r.qty)), x + Math.max(160, w - 150), drawY, COL_MUTED);
            ctx.drawTextWithShadow(textRenderer, Text.literal(formatMoney(r.signedAmount)), x + Math.max(200, w - 95), drawY, amtColor);
            drawY += rowH;
        }
    }

    private void refreshData() {
        LedgerStore store = DonutLedgerClient.store();
        List<Transaction> allTransactions = store != null ? store.snapshot() : List.of();
        storeSource = store != null ? "LedgerStore.snapshot" : "none";
        List<TxRow> all = new ArrayList<>();
        rawStoreCount = allTransactions.size();

        long now = System.currentTimeMillis();
        long cutoff = period.millis > 0 ? now - period.millis : Long.MIN_VALUE;
        List<TxRow> filtered = new ArrayList<>();
        List<Transaction> periodTransactions = new ArrayList<>();

        totalIncome = 0;
        totalExpense = 0;
        realizedProfit = 0;
        winCount = 0;
        lossCount = 0;
        inventoryCost = 0;
        inventoryQty = 0;
        openOrders = 0;

        for (Transaction transaction : allTransactions) {
            if (transaction == null || transaction.type == null) continue;
            TxRow row = toRow(transaction);
            if (row != null) all.add(row);
            long tsMs = normalizeMillis(transaction.timestamp);
            if (tsMs < cutoff) continue;
            if (row != null) filtered.add(row);
            periodTransactions.add(transaction);
            switch (transaction.type) {
                case AH_SELL, ORDER_SELL_COMPLETE -> totalIncome += Math.max(0, transaction.total);
                case AH_BUY, ORDER_BUY_COMPLETE -> totalExpense += Math.max(0, transaction.total);
                default -> { }
            }
        }

        FifoEngine.Result fifo = FifoEngine.recalculate(periodTransactions);
        realizedProfit = fifo.totalRealizedProfit.doubleValue();
        inventoryQty = (int) Math.min(Integer.MAX_VALUE, fifo.currentInventoryQty);
        inventoryCost = fifo.inventoryCost.doubleValue();
        openOrders = fifo.pendingOrdersCount;
        for (Transaction transaction : periodTransactions) {
            if (transaction.type != TransactionType.AH_SELL
                && transaction.type != TransactionType.ORDER_SELL_COMPLETE) continue;
            double profit = fifo.realizedProfitByTimestamp.getOrDefault(transaction, 0.0);
            if (profit > 0) winCount++;
            else if (profit < 0) lossCount++;
        }

        filtered.sort((a, b) -> Long.compare(normalizeMillis(b.timestamp), normalizeMillis(a.timestamp)));
        rows = filtered;
        lastKnownCount = all.size();
        lastKnownMaxTs = all.stream().mapToLong(r -> normalizeMillis(r.timestamp)).max().orElse(Long.MIN_VALUE);
        LedgerStore currentStore = DonutLedgerClient.store();
        lastKnownRevision = currentStore != null ? currentStore.revision() : Long.MIN_VALUE;
    }

    private static long normalizeMillis(long ts) {
        if (ts > 0 && ts < 10_000_000_000L) {
            return ts * 1000L;
        }
        return ts;
    }

    private List<TxRow> loadRowsFromStore(LedgerStore store) {
        List<TxRow> out = new ArrayList<>();
        if (store == null) return out;
        for (Transaction transaction : store.snapshot()) {
            TxRow row = toRow(transaction);
            if (row != null) out.add(row);
        }
        storeSource = "LedgerStore.snapshot";
        return out;
    }

    private TxRow toRow(Object tx) {
        if (tx == null) return null;
        if (tx instanceof Transaction transaction) {
            if (transaction.type == null) return null;
            Kind kind = switch (transaction.type) {
                case AH_BUY, ORDER_BUY_COMPLETE -> Kind.BUY;
                case AH_SELL, ORDER_SELL_COMPLETE -> Kind.SELL;
                case ORDER_PLACED -> Kind.ORDER;
            };
            return new TxRow(transaction.timestamp, kind, transaction.type.label,
                transaction.item == null ? "Unknown" : transaction.item,
                transaction.quantity, transaction.total, transaction.signedAmount());
        }
        long ts = readLong(tx, List.of("timestamp", "time", "createdAt", "ts"), System.currentTimeMillis());
        Object rawType = readObj(tx, List.of("type", "txType", "kind"), "TX");
        String typeName = rawType != null ? rawType.toString() : "TX";
        String label = readLabel(rawType, typeName);
        Kind kind = classifyKind(typeName, label);

        String item = String.valueOf(readObj(tx, List.of("item", "itemName", "name"), "Unknown"));
        int qty = (int) readLong(tx, List.of("quantity", "qty", "count"), 1);
        double total = readDouble(tx, List.of("total", "amount", "price"), 0.0);
        double signed = kind == Kind.SELL ? Math.abs(total) : (kind == Kind.BUY ? -Math.abs(total) : 0.0);
        return new TxRow(ts, kind, label, item, qty, total, signed);
    }

    private String readLabel(Object rawType, String fallback) {
        if (rawType != null) {
            try {
                Field f = rawType.getClass().getField("label");
                Object v = f.get(rawType);
                if (v != null) return String.valueOf(v);
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    private Kind classifyKind(String typeName, String label) {
        String s = (typeName + " " + label).toUpperCase(Locale.ROOT);
        if (s.contains("SELL") || s.contains("SOLD") || label.contains("売却") || label.contains("売")) {
            return Kind.SELL;
        }
        if (s.contains("BUY") || s.contains("BOUGHT") || label.contains("購入") || label.contains("買")) {
            return Kind.BUY;
        }
        if (s.contains("ORDER") || s.contains("LIST") || label.contains("注文") || label.contains("出品")) {
            return Kind.ORDER;
        }
        return Kind.OTHER;
    }

    private Object readObj(Object target, List<String> names, Object fallback) {
        for (String n : names) {
            try {
                Method m = target.getClass().getMethod(n);
                return m.invoke(target);
            } catch (Exception ignored) {
            }
            try {
                Field f = target.getClass().getField(n);
                return f.get(target);
            } catch (Exception ignored) {
            }
            try {
                Field f = target.getClass().getDeclaredField(n);
                f.setAccessible(true);
                return f.get(target);
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    private long readLong(Object target, List<String> names, long fallback) {
        Object v = readObj(target, names, null);
        return v instanceof Number n ? n.longValue() : fallback;
    }

    private double readDouble(Object target, List<String> names, double fallback) {
        Object v = readObj(target, names, null);
        return v instanceof Number n ? n.doubleValue() : fallback;
    }

    private boolean invokeStoreUndo() {
        LedgerStore s = DonutLedgerClient.store();
        if (s == null) return false;
        for (String name : List.of("undoLast", "removeLast", "undo")) {
            try {
                Method m = s.getClass().getMethod(name);
                Object r = m.invoke(s);
                return !(r instanceof Boolean b) || b;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private String invokeExportCsv() {
        LedgerStore store = DonutLedgerClient.store();
        if (store == null) return "CSV出力に失敗: 保存先がありません";
        try {
            return "CSV出力完了: " + store.exportCsv();
        } catch (java.io.IOException e) {
            return "CSV出力に失敗: " + e.getMessage();
        }
    }

    private boolean isDebugEnabled() {
        LedgerConfig cfg = DonutLedgerClient.config();
        if (cfg == null) return false;
        try {
            Field f = cfg.getClass().getField("debugUnmatched");
            return f.getBoolean(cfg);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String trimText(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private static String formatMoney(double v) {
        String sign = v < 0 ? "-" : "";
        double abs = Math.abs(v);
        if (abs >= 1_000_000_000) return sign + String.format(Locale.ROOT, "$%.2fB", abs / 1_000_000_000);
        if (abs >= 1_000_000) return sign + String.format(Locale.ROOT, "$%.2fM", abs / 1_000_000);
        if (abs >= 1_000) return sign + String.format(Locale.ROOT, "$%.1fK", abs / 1_000);
        return sign + String.format(Locale.ROOT, "$%.2f", abs);
    }

    private enum Kind { BUY, SELL, ORDER, OTHER }

    private record TxRow(long timestamp, Kind kind, String typeLabel, String item, int qty, double total, double signedAmount) {}
}
