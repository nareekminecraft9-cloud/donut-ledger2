package io.github.donutledger;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Lunar Client 風ダークテーマの 10 ページ対応 GUI。 */
public final class LedgerScreen extends Screen {
    private enum Page {
        DASHBOARD("Dashboard"),
        AH("AH Trading"),
        ORDER("ORDER Trading"),
        ORDER_TO_AH("ORDER → AH"),
        PROFIT_STATS("Profit Stats"),
        ITEM_STATS("Item Stats"),
        INVENTORY("Inventory"),
        ACTIVE_ORDERS("Active Orders"),
        HISTORY("History"),
        SETTINGS("Settings");

        final String label;
        Page(String label) { this.label = label; }
    }

    private enum Period {
        TODAY("Today"), WEEK("7 Days"), MONTH("30 Days"), ALL("All Time");
        final String label;
        Period(String label) { this.label = label; }
    }

    private Page page = Page.DASHBOARD;
    private Period period = Period.ALL;
    private int scroll = 0;
    private String historyFilter = "ALL";
    private boolean sortNewest = true;
    private String statusMsg = "";

    public LedgerScreen() {
        super(Text.literal("Donut Ledger"));
    }

    private long periodFrom() {
        long now = System.currentTimeMillis();
        return switch (period) {
            case TODAY -> LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            case WEEK -> now - 7L * 24 * 3600 * 1000;
            case MONTH -> now - 30L * 24 * 3600 * 1000;
            case ALL -> 0L;
        };
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        c.fill(0, 0, width, height, 0xCC07090F);

        int panelW = Math.min(860, width - 28);
        int panelH = Math.min(500, height - 28);
        int left = (width - panelW) / 2;
        int top = (height - panelH) / 2;
        int right = left + panelW;
        int bottom = top + panelH;

        c.fill(left - 1, top - 1, right + 1, bottom + 1, 0xFF2B3245);
        c.fill(left, top, right, bottom, 0xFF0E111A);

        int sideW = 148;
        c.fill(left, top, left + sideW, bottom, 0xFF121622);
        c.drawText(textRenderer, "DONUT LEDGER", left + 16, top + 18, 0xFFF3F6FC, false);
        c.drawText(textRenderer, "v2.0  DonutSMP", left + 16, top + 31, 0xFF7B87FF, false);

        Page[] pages = Page.values();
        int navY = top + 56;
        for (int i = 0; i < pages.length; i++) {
            int y = navY + i * 32;
            boolean sel = page == pages[i];
            boolean hov = mouseX >= left + 8 && mouseX <= left + sideW - 8 && mouseY >= y && mouseY <= y + 26;
            int bg = sel ? 0xFF282F4E : (hov ? 0xFF1B2133 : 0x00000000);
            if (bg != 0) c.fill(left + 8, y, left + sideW - 8, y + 26, bg);
            if (sel) c.fill(left + 8, y, left + 11, y + 26, 0xFF7C5CFF);
            c.drawText(textRenderer, pages[i].label, left + 18, y + 9, sel ? 0xFFFFFFFF : 0xFFAAB4C8, false);
        }

        int contentX = left + sideW + 16;
        int contentW = panelW - sideW - 32;
        c.drawText(textRenderer, page.label.toUpperCase(Locale.ROOT), contentX, top + 18, 0xFFF3F6FC, false);
        c.drawText(textRenderer, "ESC Close", right - 68, top + 18, 0xFF7D879C, false);
        if (!statusMsg.isEmpty()) {
            c.drawText(textRenderer, statusMsg, contentX, bottom - 18, 0xFF8CE0A8, false);
        }

        LedgerStore store = DonutLedgerClient.store();
        FifoEngine.Result fifo = store.fifo();
        LedgerStats.Summary stats = LedgerStats.compute(store.snapshot(), fifo, periodFrom());

        int bodyY = top + 46;
        int bodyH = panelH - 72;

        switch (page) {
            case DASHBOARD -> drawDashboard(c, contentX, bodyY, contentW, stats);
            case AH -> drawTxList(c, contentX, bodyY, contentW, bodyH, filterList(store.snapshot(), "AH"));
            case ORDER -> drawTxList(c, contentX, bodyY, contentW, bodyH, filterList(store.snapshot(), "ORDER"));
            case ORDER_TO_AH -> drawRoutePage(c, contentX, bodyY, contentW, stats, store.snapshot());
            case PROFIT_STATS -> drawProfitStats(c, contentX, bodyY, contentW, stats);
            case ITEM_STATS -> drawItemStats(c, contentX, bodyY, contentW, bodyH, stats);
            case INVENTORY -> drawInventory(c, contentX, bodyY, contentW, bodyH, fifo);
            case ACTIVE_ORDERS -> drawOrders(c, contentX, bodyY, contentW, bodyH, fifo);
            case HISTORY -> drawHistoryPage(c, contentX, bodyY, contentW, bodyH, store.snapshot(), mouseX, mouseY);
            case SETTINGS -> drawSettings(c, contentX, bodyY, contentW, mouseX, mouseY);
        }

        super.render(c, mouseX, mouseY, delta);
    }

    private void drawCard(DrawContext c, int x, int y, int w, String label, String val, int color) {
        c.fill(x, y, x + w, y + 48, 0xFF171C2C);
        c.fill(x, y, x + w, y + 2, 0xFF3E4B7A);
        c.drawText(textRenderer, label, x + 8, y + 8, 0xFF8F9BB3, false);
        c.drawText(textRenderer, val, x + 8, y + 26, color, false);
    }

    private int profitColor(double v) {
        return v > 0 ? 0xFF55E6A5 : (v < 0 ? 0xFFFF6B6B : 0xFFE2E8F0);
    }

    private void drawDashboard(DrawContext c, int x, int y, int w, LedgerStats.Summary s) {
        int gap = 8;
        int cw = (w - gap * 2) / 3;
        drawCard(c, x, y, cw, "Total Revenue", Formats.money(s.revenue), 0xFF55E6A5);
        drawCard(c, x + cw + gap, y, cw, "Total Expenses", Formats.money(s.expense), 0xFFF6C177);
        drawCard(c, x + (cw + gap) * 2, y, cw, "Total Net Profit", Formats.signedMoney(s.netProfit), profitColor(s.netProfit));

        int y2 = y + 58;
        int cw4 = (w - gap * 3) / 4;
        drawCard(c, x, y2, cw4, "AH Profit", Formats.signedMoney(s.ahProfit), profitColor(s.ahProfit));
        drawCard(c, x + cw4 + gap, y2, cw4, "ORDER Profit", Formats.signedMoney(s.orderProfit), profitColor(s.orderProfit));
        drawCard(c, x + (cw4 + gap) * 2, y2, cw4, "ORDER→AH", Formats.signedMoney(s.orderToAhProfit), profitColor(s.orderToAhProfit));
        drawCard(c, x + (cw4 + gap) * 3, y2, cw4, "AH→ORDER", Formats.signedMoney(s.ahToOrderProfit), profitColor(s.ahToOrderProfit));

        int y3 = y2 + 58;
        drawCard(c, x, y3, cw, "Transactions", String.valueOf(s.totalTransactions), 0xFFE2E8F0);
        drawCard(c, x + cw + gap, y3, cw, "Items Bought / Sold", s.totalItemsBought + " / " + s.totalItemsSold, 0xFFE2E8F0);
        drawCard(c, x + (cw + gap) * 2, y3, cw, "Est. Inventory", s.currentInventoryQty + " (" + Formats.money(s.inventoryCost) + ")", 0xFF8AA4FF);

        int y4 = y3 + 58;
        drawCard(c, x, y4, cw, "Pending Orders", String.valueOf(s.pendingOrders), 0xFFE2E8F0);
        drawCard(c, x, y4, cw, "Pending Orders", String.valueOf(s.pendingOrders), 0xFFE2E8F0);
        drawCard(c, x + cw + gap, y4, cw, "Active AH Listings", String.valueOf(s.activeAhListings), 0xFFE2E8F0);
        drawCard(c, x + (cw + gap) * 2, y4, cw, "Period", period.label, 0xFF7C5CFF);
    }

    private void drawRoutePage(DrawContext c, int x, int y, int w, LedgerStats.Summary s, List<Transaction> all) {
        drawCard(c, x, y, w / 2 - 4, "ORDER → AH Profit", Formats.signedMoney(s.orderToAhProfit), profitColor(s.orderToAhProfit));
        drawCard(c, x + w / 2 + 4, y, w / 2 - 4, "AH → ORDER Profit", Formats.signedMoney(s.ahToOrderProfit), profitColor(s.ahToOrderProfit));
        List<Transaction> routeTx = new ArrayList<>();
        for (Transaction t : all) {
            if ("ORDER".equals(t.sourceChannel) && "AH".equals(t.destinationChannel)) routeTx.add(t);
        }
        drawTxList(c, x, y + 60, w, 300, routeTx);
    }

    private void drawProfitStats(DrawContext c, int x, int y, int w, LedgerStats.Summary s) {
        c.fill(x, y, x + w, y + 26, 0xFF171C2C);
        Period[] ps = Period.values();
        int bw = w / ps.length;
        for (int i = 0; i < ps.length; i++) {
            boolean sel = period == ps[i];
            c.fill(x + i * bw + 2, y + 2, x + (i + 1) * bw - 2, y + 24, sel ? 0xFF4C5BFF : 0xFF22293F);
            c.drawCenteredTextWithShadow(textRenderer, ps[i].label, x + i * bw + bw / 2, y + 9, 0xFFFFFFFF);
        }
        drawDashboard(c, x, y + 36, w, s);
    }

    private void drawItemStats(DrawContext c, int x, int y, int w, int h, LedgerStats.Summary s) {
        List<LedgerStats.ItemStat> list = s.itemsByProfit();
        if (list.isEmpty()) {
            c.drawText(textRenderer, "取引データがありません。", x, y + 10, 0xFF8F9BB3, false);
            return;
        }
        int rowH = 26;
        int maxRows = Math.max(1, h / rowH);
        int start = Math.max(0, Math.min(scroll, Math.max(0, list.size() - maxRows)));
        for (int i = 0; i < maxRows && start + i < list.size(); i++) {
            LedgerStats.ItemStat st = list.get(start + i);
            int ry = y + i * rowH;
            c.fill(x, ry, x + w, ry + rowH - 3, 0xFF161B2B);
            c.drawText(textRenderer, Formats.truncate(st.name, 22), x + 8, ry + 7, 0xFFE2E8F0, false);
            c.drawText(textRenderer, "B:" + st.boughtQty + " S:" + st.soldQty + " Inv:" + st.currentInventory, x + 160, ry + 7, 0xFF9AA5B8, false);
            c.drawText(textRenderer, Formats.signedMoney(st.realizedProfit), x + w - 95, ry + 7, profitColor(st.realizedProfit), false);
        }
    }

    private void drawInventory(DrawContext c, int x, int y, int w, int h, FifoEngine.Result fifo) {
        c.drawText(textRenderer, "※取引履歴に基づく推定在庫（FIFO残ロット）", x, y, 0xFFF6C177, false);
        List<InventoryLot> lots = fifo.activeLots;
        if (lots.isEmpty()) {
            c.drawText(textRenderer, "在庫ロットはありません。", x, y + 20, 0xFF8F9BB3, false);
            return;
        }
        int rowH = 26;
        int start = Math.max(0, Math.min(scroll, Math.max(0, lots.size() - 1)));
        for (int i = 0; i < (h - 20) / rowH && start + i < lots.size(); i++) {
            InventoryLot lot = lots.get(start + i);
            int ry = y + 20 + i * rowH;
            c.fill(x, ry, x + w, ry + rowH - 3, 0xFF161B2B);
            c.drawText(textRenderer, Formats.truncate(lot.item, 22) + " [" + lot.source + "]", x + 8, ry + 7, 0xFFE2E8F0, false);
            c.drawText(textRenderer, "残" + lot.remainingQty + "/" + lot.originalQty + "  @" + Formats.money(lot.unitCost), x + 220, ry + 7, 0xFF9AA5B8, false);
            c.drawText(textRenderer, Formats.money(lot.unitCost * lot.remainingQty), x + w - 90, ry + 7, 0xFF8AA4FF, false);
        }
    }

    private void drawOrders(DrawContext c, int x, int y, int w, int h, FifoEngine.Result fifo) {
        List<OrderRecord> orders = fifo.orders;
        if (orders.isEmpty()) {
            c.drawText(textRenderer, "記録された ORDER はありません。", x, y + 10, 0xFF8F9BB3, false);
            return;
        }
        int rowH = 28;
        for (int i = 0; i < orders.size() && i < h / rowH; i++) {
            OrderRecord o = orders.get(orders.size() - 1 - i);
            int ry = y + i * rowH;
            c.fill(x, ry, x + w, ry + rowH - 3, 0xFF161B2B);
            c.drawText(textRenderer, "[" + o.status.label + "] " + Formats.truncate(o.item, 20), x + 8, ry + 8, 0xFFE2E8F0, false);
            c.drawText(textRenderer, o.deliveredQty + "/" + o.orderedQty + " (残 " + o.remainingQty() + ")", x + 240, ry + 8, 0xFF9AA5B8, false);
            c.drawText(textRenderer, Formats.shortTime(o.createdAt), x + w - 88, ry + 8, 0xFF7D879C, false);
        }
    }

    private void drawHistoryPage(DrawContext c, int x, int y, int w, int h, List<Transaction> all, int mx, int my) {
        String[] filters = {"ALL", "AH", "ORDER", "BUY", "SELL"};
        int bw = 72;
        for (int i = 0; i < filters.length; i++) {
            boolean sel = historyFilter.equals(filters[i]);
            c.fill(x + i * (bw + 4), y, x + i * (bw + 4) + bw, y + 20, sel ? 0xFF4C5BFF : 0xFF1D2436);
            c.drawCenteredTextWithShadow(textRenderer, filters[i], x + i * (bw + 4) + bw / 2, y + 6, 0xFFFFFFFF);
        }
        c.fill(x + w - 88, y, x + w, y + 20, 0xFF22293F);
        c.drawCenteredTextWithShadow(textRenderer, sortNewest ? "Newest ↓" : "Oldest ↑", x + w - 44, y + 6, 0xFFFFFFFF);
        drawTxList(c, x, y + 28, w, h - 28, filterList(all, historyFilter));
    }

    private List<Transaction> filterList(List<Transaction> all, String mode) {
        List<Transaction> out = new ArrayList<>();
        for (Transaction t : all) {
            if (t == null || t.type == null) continue;
            boolean ok = switch (mode) {
                case "AH" -> t.type.isAh();
                case "ORDER" -> t.type.isOrder();
                case "BUY" -> t.type.isPurchase();
                case "SELL" -> t.type.isSale();
                default -> true;
            };
            if (ok) out.add(t);
        }
        if (sortNewest) Collections.reverse(out);
        return out;
    }

    private void drawTxList(DrawContext c, int x, int y, int w, int h, List<Transaction> list) {
        if (list.isEmpty()) {
            c.drawText(textRenderer, "該当する取引はありません。", x, y + 10, 0xFF8F9BB3, false);
            return;
        }
        int rowH = 26;
        int maxRows = Math.max(1, h / rowH);
        int start = Math.max(0, Math.min(scroll, Math.max(0, list.size() - maxRows)));
        for (int i = 0; i < maxRows && start + i < list.size(); i++) {
            Transaction t = list.get(start + i);
            int ry = y + i * rowH;
            c.fill(x, ry, x + w, ry + rowH - 3, 0xFF161B2B);
            c.drawText(textRenderer, Formats.shortTime(t.timestamp) + " [" + t.type.label + "] "
                + Formats.truncate(t.item, 18) + " x" + t.quantity, x + 8, ry + 7, 0xFFE2E8F0, false);
            c.drawText(textRenderer, Formats.money(t.total), x + w - 95, ry + 7,
                t.type.isSale() ? 0xFF55E6A5 : (t.type.isPurchase() ? 0xFFF6C177 : 0xFF9AA5B8), false);
        }
    }

    private void drawSettings(DrawContext c, int x, int y, int w, int mx, int my) {
        LedgerConfig cfg = DonutLedgerClient.config();
        drawToggle(c, x, y, w, "Automatic Tracking", cfg.autoTracking);
        drawToggle(c, x, y + 34, w, "Record Notifications", cfg.notifyOnRecord);
        drawToggle(c, x, y + 68, w, "Debug Mode (Unmatched)", cfg.debugUnmatched);
        drawToggle(c, x, y + 102, w, "Unmatched Message Logging", cfg.logUnmatchedToFile);
        c.fill(x, y + 144, x + 160, y + 170, 0xFF3E4B7A);
        c.drawCenteredTextWithShadow(textRenderer, "Export CSV", x + 80, y + 153, 0xFFFFFFFF);
    }

    private void drawToggle(DrawContext c, int x, int y, int w, String label, boolean on) {
        c.fill(x, y, x + w, y + 28, 0xFF171C2C);
        c.drawText(textRenderer, label, x + 12, y + 10, 0xFFE2E8F0, false);
        c.fill(x + w - 58, y + 5, x + w - 10, y + 23, on ? 0xFF2E8B67 : 0xFF474E61);
        c.drawCenteredTextWithShadow(textRenderer, on ? "ON" : "OFF", x + w - 34, y + 10, 0xFFFFFFFF);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        scroll = Math.max(0, scroll - (int) Math.signum(verticalAmount) * 2);
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int panelW = Math.min(860, width - 28);
        int panelH = Math.min(500, height - 28);
        int left = (width - panelW) / 2;
        int top = (height - panelH) / 2;
        int sideW = 148;
        int contentX = left + sideW + 16;
        int contentW = panelW - sideW - 32;
        int bodyY = top + 46;

        int navY = top + 56;
        Page[] pages = Page.values();
        for (int i = 0; i < pages.length; i++) {
            int y = navY + i * 32;
            if (mouseX >= left + 8 && mouseX <= left + sideW - 8 && mouseY >= y && mouseY <= y + 26) {
                page = pages[i];
                scroll = 0;
                return true;
            }
        }

        if (page == Page.SETTINGS) {
            LedgerConfig cfg = DonutLedgerClient.config();
            if (hit(mouseX, mouseY, contentX, bodyY, contentW, 28)) { cfg.autoTracking = !cfg.autoTracking; DonutLedgerClient.saveConfig(); return true; }
            if (hit(mouseX, mouseY, contentX, bodyY + 34, contentW, 28)) { cfg.notifyOnRecord = !cfg.notifyOnRecord; DonutLedgerClient.saveConfig(); return true; }
            if (hit(mouseX, mouseY, contentX, bodyY + 68, contentW, 28)) { cfg.debugUnmatched = !cfg.debugUnmatched; DonutLedgerClient.saveConfig(); return true; }
            if (hit(mouseX, mouseY, contentX, bodyY + 102, contentW, 28)) { cfg.logUnmatchedToFile = !cfg.logUnmatchedToFile; DonutLedgerClient.saveConfig(); return true; }
            if (hit(mouseX, mouseY, contentX, bodyY + 144, 160, 26)) {
                try {
                    DonutLedgerClient.store().exportCsv();
                    statusMsg = "CSV exported successfully.";
                } catch (IOException e) {
                    statusMsg = "CSV export failed: " + e.getMessage();
                }
                return true;
            }
        }

        if (page == Page.PROFIT_STATS && mouseY >= bodyY && mouseY <= bodyY + 26) {
            Period[] ps = Period.values();
            int bw = contentW / ps.length;
            int idx = (int) ((mouseX - contentX) / bw);
            if (idx >= 0 && idx < ps.length) {
                period = ps[idx];
                return true;
            }
        }

        if (page == Page.HISTORY && mouseY >= bodyY && mouseY <= bodyY + 20) {
            String[] filters = {"ALL", "AH", "ORDER", "BUY", "SELL"};
            for (int i = 0; i < filters.length; i++) {
                if (hit(mouseX, mouseY, contentX + i * 76, bodyY, 72, 20)) {
                    historyFilter = filters[i];
                    scroll = 0;
                    return true;
                }
            }
            if (hit(mouseX, mouseY, contentX + contentW - 88, bodyY, 88, 20)) {
                sortNewest = !sortNewest;
                scroll = 0;
                return true;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
