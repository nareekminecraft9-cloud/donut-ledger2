package io.github.donutledger;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** AH / ORDER の収支・FIFO在庫・注文状況を一覧表示する画面。 */
public class LedgerScreen extends Screen {
    private enum Tab {
        OVERVIEW("概要"),
        FIFO("FIFO在庫"),
        ORDERS("注文"),
        HISTORY("履歴");

        final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    private enum Period {
        ALL("全期間", 0L),
        TODAY("24時間", 24L * 60L * 60L * 1000L),
        WEEK("7日間", 7L * 24L * 60L * 60L * 1000L);

        final String label;
        final long durationMillis;

        Period(String label, long durationMillis) {
            this.label = label;
            this.durationMillis = durationMillis;
        }
    }

    private final Screen parent;
    private final LedgerStore store;
    private final LedgerConfig config;

    private Tab tab = Tab.OVERVIEW;
    private Period period = Period.ALL;
    private int scrollOffset = 0;

    private List<Transaction> transactions = List.of();
    private FifoEngine.Result fifo = new FifoEngine.Result();
    private LedgerStats.Summary stats = new LedgerStats.Summary();

    public LedgerScreen(Screen parent, LedgerStore store, LedgerConfig config) {
        super(Text.literal("Donut Ledger"));
        this.parent = parent;
        this.store = store;
        this.config = config;
    }

    @Override
    protected void init() {
        reloadData();

        int topY = 12;
        int x = 12;
        for (Tab t : Tab.values()) {
            addDrawableChild(ButtonWidget.builder(Text.literal(t.label), btn -> {
                this.tab = t;
                this.scrollOffset = 0;
            }).dimensions(x, topY, 64, 20).build());
            x += 68;
        }

        int periodX = this.width - 12 - 64;
        addDrawableChild(ButtonWidget.builder(Text.literal("期間: " + period.label), btn -> {
            Period[] values = Period.values();
            this.period = values[(this.period.ordinal() + 1) % values.length];
            btn.setMessage(Text.literal("期間: " + this.period.label));
            this.scrollOffset = 0;
            reloadData();
        }).dimensions(periodX, topY, 64, 20).build());

        int bottomY = this.height - 30;
        addDrawableChild(ButtonWidget.builder(Text.literal("更新"), btn -> reloadData())
            .dimensions(12, bottomY, 60, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("↑"), btn -> scrollOffset = Math.max(0, scrollOffset - 5))
            .dimensions(78, bottomY, 32, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("↓"), btn -> scrollOffset += 5)
            .dimensions(114, bottomY, 32, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("閉じる"), btn -> close())
            .dimensions(this.width - 72, bottomY, 60, 20).build());
    }

    private void reloadData() {
        List<Transaction> snapshot = store != null ? store.snapshot() : List.of();
        List<Transaction> copy = new ArrayList<>(snapshot);
        copy.sort(Comparator.comparingLong((Transaction t) -> t.timestamp).reversed());
        this.transactions = copy;

        this.fifo = FifoEngine.recalculate(snapshot);
        long fromMillis = period.durationMillis == 0L
            ? 0L
            : Math.max(0L, System.currentTimeMillis() - period.durationMillis);
        this.stats = LedgerStats.compute(snapshot, fromMillis);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        super.render(context, mouseX, mouseY, delta);

        int y = 44;
        int left = 16;

        switch (tab) {
            case OVERVIEW -> renderOverview(context, left, y);
            case FIFO -> renderFifo(context, left, y);
            case ORDERS -> renderOrders(context, left, y);
            case HISTORY -> renderHistory(context, left, y);
        }
    }

    private void renderOverview(DrawContext context, int x, int startY) {
        List<String> lines = List.of(
            "取引件数: " + stats.total() + " (AH買 " + stats.ahPurchases + " / AH売 " + stats.ahSales
                + " / Ord置 " + stats.ordersPlaced + " / Ord買 " + stats.ordersBought + " / Ord売 " + stats.ordersSold + ")",
            "収入: " + formatMoney(stats.income) + " / 支出: " + formatMoney(stats.expense) + " / 純利益: " + formatMoney(stats.net),
            "アイテム損益合計: +" + formatMoney(stats.profits) + " / -" + formatMoney(stats.losses),
            "FIFO 実現利益合計: " + formatMoney(fifo.totalRealizedProfit),
            "  AH→AH: " + formatMoney(fifo.ahToAhProfit)
                + "  AH→ORDER: " + formatMoney(fifo.ahToOrderProfit)
                + "  ORDER→AH: " + formatMoney(fifo.orderToAhProfit)
                + "  ORDER→ORDER: " + formatMoney(fifo.orderToOrderProfit),
            "現在庫数量: " + fifo.currentInventoryQty + " / 在庫原価: " + formatMoney(fifo.inventoryCost),
            "未完了 ORDER (概算): " + formatMoney(stats.pendingOrders) + " (件数: " + fifo.pendingOrdersCount + ")",
            "出品中 AH (推定): " + fifo.activeAhListingsCount
        );
        drawLines(context, x, startY, lines);
    }

    private void renderFifo(DrawContext context, int x, int startY) {
        List<String> lines = new ArrayList<>();
        lines.add("ロット数: " + fifo.activeLots.size() + " / 合計数量: " + fifo.currentInventoryQty
            + " / 原価: " + formatMoney(fifo.inventoryCost));
        for (InventoryLot lot : fifo.activeLots) {
            lines.add(String.format(Locale.ROOT, "[%s] %s: %d/%d @ %s",
                lot.source,
                lot.item,
                lot.remainingQty,
                lot.originalQty,
                formatMoney(lot.unitCost)));
        }
        drawLines(context, x, startY, lines);
    }

    private void renderOrders(DrawContext context, int x, int startY) {
        List<String> lines = new ArrayList<>();
        lines.add("注文記録数: " + fifo.orders.size() + " / 未完了: " + fifo.pendingOrdersCount);
        for (OrderRecord order : fifo.orders) {
            lines.add(String.format(Locale.ROOT, "%s [%s] %s: %d/%d @ %s",
                order.id,
                order.status.label,
                order.item,
                order.deliveredQty,
                order.orderedQty,
                formatMoney(order.unitPrice)));
        }
        drawLines(context, x, startY, lines);
    }

    private void renderHistory(DrawContext context, int x, int startY) {
        List<String> lines = new ArrayList<>();
        for (Transaction t : transactions) {
            double realized = fifo.realizedProfitByTimestamp.getOrDefault(t.timestamp, 0.0);
            lines.add(String.format(Locale.ROOT, "%s [%s] %s x%d (%s) 利益:%s",
                Formats.time(t.timestamp),
                t.type.label,
                t.item,
                t.quantity,
                formatMoney(t.total),
                formatMoney(realized)));
        }
        drawLines(context, x, startY, lines);
    }

    private void drawLines(DrawContext context, int x, int startY, List<String> lines) {
        int maxRows = Math.max(1, (this.height - startY - 40) / 12);
        int clampedOffset = Math.min(scrollOffset, Math.max(0, lines.size() - maxRows));
        scrollOffset = clampedOffset;

        int end = Math.min(lines.size(), clampedOffset + maxRows);
        int y = startY;
        for (int i = clampedOffset; i < end; i++) {
            context.drawTextWithShadow(this.textRenderer, lines.get(i), x, y, 0xFFFFFF);
            y += 12;
        }
    }

    private static String formatMoney(double value) {
        return Formats.money(value);
    }

    private static String formatMoney(BigDecimal value) {
        return Formats.money(value == null ? 0.0 : value.doubleValue());
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(parent);
        }
    }
}
