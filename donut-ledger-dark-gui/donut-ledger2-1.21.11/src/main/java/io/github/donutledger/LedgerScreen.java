package io.github.donutledger;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.List;

/** 黒基調の取引ダッシュボード。 */
public final class LedgerScreen extends Screen {
    private enum Page { DASHBOARD, AH, ORDER, ITEMS, HISTORY }
    private Page page = Page.DASHBOARD;

    public LedgerScreen() {
        super(Text.literal("Donut Ledger"));
    }

    @Override
    protected void init() {
        // レイアウトは画面サイズに応じて render() 内で配置する。
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xFF090B10);
        int panelW = Math.min(760, width - 32);
        int left = (width - panelW) / 2;
        int top = Math.max(12, (height - 440) / 2);
        int right = left + panelW;

        context.fill(left, top, right, top + 58, 0xFF11151D);
        context.drawText(textRenderer, Text.literal("DONUT LEDGER"), left + 22, top + 16, 0xFFF4F6FA, false);
        context.drawText(textRenderer, Text.literal("TRADING ANALYTICS  /  DONUTSMP"), left + 22, top + 34, 0xFF8993A4, false);

        String[] labels = {"OVERVIEW", "AH TRADING", "ORDER", "ITEMS", "HISTORY"};
        Page[] pages = Page.values();
        int tabY = top + 72;
        int tabW = (panelW - 16) / labels.length;
        for (int i = 0; i < labels.length; i++) {
            int x = left + 8 + i * tabW;
            boolean selected = page == pages[i];
            context.fill(x, tabY, x + tabW - 5, tabY + 30, selected ? 0xFF263B32 : 0xFF171C25);
            context.drawCenteredTextWithShadow(textRenderer, labels[i], x + (tabW - 5) / 2, tabY + 11,
                selected ? 0xFF8CE0A8 : 0xFFB8C0CC);
        }

        LedgerStats.Summary stats = LedgerStats.compute(DonutLedgerClient.store().snapshot(), 0);
        int contentY = tabY + 46;
        switch (page) {
            case DASHBOARD -> drawDashboard(context, left, contentY, panelW, stats);
            case AH -> drawCategory(context, left, contentY, panelW, "AH TRADING",
                "AH purchases: " + stats.ahPurchases, "AH sales: " + stats.ahSales,
                "AH cash flow: " + Formats.signedMoney(stats.income - stats.expense));
            case ORDER -> drawCategory(context, left, contentY, panelW, "ORDER TRADING",
                "Orders placed: " + stats.ordersPlaced, "Orders filled by you: " + stats.ordersSold,
                "Orders filled for you: " + stats.ordersBought,
                "Pending estimate: " + Formats.money(stats.pendingOrders));
            case ITEMS -> drawItems(context, left, contentY, panelW, stats);
            case HISTORY -> drawHistory(context, left, contentY, panelW);
        }

        context.drawText(textRenderer, Text.literal("ESC  CLOSE"), right - 86, top + 34, 0xFF7E8999, false);
        super.render(context, mouseX, mouseY, delta);
    }

    private void drawDashboard(DrawContext c, int x, int y, int w, LedgerStats.Summary s) {
        c.drawText(textRenderer, "YOUR PERFORMANCE", x + 12, y, 0xFF9BA6B6, false);
        int cardY = y + 22;
        int gap = 10;
        int cardW = (w - 24 - gap * 2) / 3;
        drawCard(c, x + 12, cardY, cardW, "TOTAL INCOME", Formats.money(s.income), 0xFF8CE0A8);
        drawCard(c, x + 12 + cardW + gap, cardY, cardW, "TOTAL EXPENSE", Formats.money(s.expense), 0xFFE7B56C);
        drawCard(c, x + 12 + (cardW + gap) * 2, cardY, cardW, "NET CASH FLOW", Formats.signedMoney(s.net),
            s.net >= 0 ? 0xFF8CE0A8 : 0xFFFF7777);

        int boxY = cardY + 92;
        c.fill(x + 12, boxY, x + w - 12, boxY + 112, 0xFF121821);
        c.drawText(textRenderer, "TRADE BREAKDOWN", x + 26, boxY + 14, 0xFFE6EAF0, false);
        c.drawText(textRenderer, "AH purchases   " + s.ahPurchases + "     AH sales   " + s.ahSales,
            x + 26, boxY + 40, 0xFFB8C0CC, false);
        c.drawText(textRenderer, "ORDER placed   " + s.ordersPlaced + "     ORDER buys   " + s.ordersBought
            + "     ORDER sells   " + s.ordersSold, x + 26, boxY + 62, 0xFFB8C0CC, false);
        c.drawText(textRenderer, "Transactions recorded   " + s.total(), x + 26, boxY + 84, 0xFF8B96A7, false);
        c.drawText(textRenderer, "Note: net cash flow is not yet item-matched flip profit.",
            x + 12, boxY + 126, 0xFFE0B16B, false);
    }

    private void drawCard(DrawContext c, int x, int y, int w, String title, String value, int color) {
        c.fill(x, y, x + w, y + 78, 0xFF171D27);
        c.drawText(textRenderer, title, x + 12, y + 12, 0xFF929DAD, false);
        c.drawText(textRenderer, value, x + 12, y + 39, color, false);
    }

    private void drawCategory(DrawContext c, int x, int y, int w, String title, String... lines) {
        c.fill(x + 12, y, x + w - 12, y + 190, 0xFF121821);
        c.drawText(textRenderer, title, x + 28, y + 18, 0xFFE9EDF3, false);
        for (int i = 0; i < lines.length; i++) {
            c.drawText(textRenderer, lines[i], x + 28, y + 52 + i * 25, 0xFFB8C0CC, false);
        }
    }

    private void drawItems(DrawContext c, int x, int y, int w, LedgerStats.Summary s) {
        c.drawText(textRenderer, "ITEM PROFIT OVERVIEW", x + 12, y, 0xFFE9EDF3, false);
        List<LedgerStats.ItemStat> items = s.itemsByImpact();
        int shown = Math.min(items.size(), 8);
        if (shown == 0) {
            c.drawText(textRenderer, "No item transactions recorded yet.", x + 12, y + 34, 0xFF929DAD, false);
            return;
        }
        for (int i = 0; i < shown; i++) {
            LedgerStats.ItemStat item = items.get(i);
            int rowY = y + 28 + i * thirty();
            c.fill(x + 12, rowY, x + w - 12, rowY + 25, 0xFF151B24);
            c.drawText(textRenderer, item.name, x + 22, rowY + 8, 0xFFE2E7EE, false);
            c.drawText(textRenderer, Formats.signedMoney(item.net()), x + w - 142, rowY + 8,
                item.net() >= 0 ? 0xFF8CE0A8 : 0xFFFF7777, false);
        }
    }

    private int thirty() { return 30; }

    private void drawHistory(DrawContext c, int x, int y, int w) {
        List<Transaction> all = DonutLedgerClient.store().snapshot();
        c.drawText(textRenderer, "RECENT TRANSACTIONS", x + 12, y, 0xFFE9EDF3, false);
        int shown = Math.min(8, all.size());
        if (shown == 0) {
            c.drawText(textRenderer, "No transactions recorded yet.", x + 12, y + 34, 0xFF929DAD, false);
            return;
        }
        for (int i = 0; i < shown; i++) {
            Transaction t = all.get(all.size() - 1 - i);
            int rowY = y + 27 + i * 30;
            c.fill(x + 12, rowY, x + w - 12, rowY + 25, 0xFF151B24);
            String line = t.type.label + "  " + t.item + " x" + t.quantity;
            c.drawText(textRenderer, line, x + 22, rowY + 8, 0xFFE2E7EE, false);
            c.drawText(textRenderer, Formats.money(t.total), x + w - 125, rowY + 8, 0xFF8CE0A8, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int panelW = Math.min(760, width - 32);
            int left = (width - panelW) / 2;
            int top = Math.max(12, (height - 440) / 2);
            int tabY = top + 72;
            int tabW = (panelW - 16) / 5;
            if (mouseY >= tabY && mouseY <= tabY + 30 && mouseX >= left + 8 && mouseX < left + 8 + tabW * 5) {
                int index = Math.min(4, (int) ((mouseX - (left + 8)) / tabW));
                page = Page.values()[index];
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
