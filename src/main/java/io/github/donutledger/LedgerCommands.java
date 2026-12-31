package io.github.donutledger;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.MinecraftClient;
import net.minecraft.command.CommandRegistryAccess;
import net.minecraft.command.CommandSource;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/** /ledger コマンド群。 */
public final class LedgerCommands {
    private LedgerCommands() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher,
                                CommandRegistryAccess registryAccess) {
        dispatcher.register(ClientCommandManager.literal("ledger")
            .executes(ctx -> {
                MinecraftClient client = MinecraftClient.getInstance();
                client.execute(() -> client.setScreen(new LedgerScreen()));
                return 1;
            })
            .then(ClientCommandManager.literal("summary")
                .executes(ctx -> summary(ctx.getSource(), "all"))
                .then(ClientCommandManager.argument("period", StringArgumentType.word())
                    .suggests((c, b) -> CommandSource.suggestMatching(List.of("today", "week", "month", "all"), b))
                    .executes(ctx -> summary(ctx.getSource(), StringArgumentType.getString(ctx, "period")))))
            .then(ClientCommandManager.literal("history")
                .executes(ctx -> history(ctx.getSource(), 10))
                .then(ClientCommandManager.argument("count", IntegerArgumentType.integer(1, 50))
                    .executes(ctx -> history(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
            .then(ClientCommandManager.literal("items")
                .executes(ctx -> items(ctx.getSource(), 10))
                .then(ClientCommandManager.argument("count", IntegerArgumentType.integer(1, 50))
                    .executes(ctx -> items(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
            .then(ClientCommandManager.literal("export")
                .executes(ctx -> export(ctx.getSource())))
            .then(ClientCommandManager.literal("undo")
                .executes(ctx -> undo(ctx.getSource())))
            .then(ClientCommandManager.literal("reload")
                .executes(ctx -> {
                    DonutLedgerClient.reload();
                    ctx.getSource().sendFeedback(Text.literal("[Donut Ledger] 設定を再読み込みしました"));
                    return 1;
                }))
            .then(ClientCommandManager.literal("debug")
                .executes(ctx -> debug(ctx.getSource(), !DonutLedgerClient.config().debugUnmatched))
                .then(ClientCommandManager.literal("on").executes(ctx -> debug(ctx.getSource(), true)))
                .then(ClientCommandManager.literal("off").executes(ctx -> debug(ctx.getSource(), false)))));
    }

    private static long periodStart(String period) {
        long now = System.currentTimeMillis();
        return switch (period.toLowerCase()) {
            case "today" -> LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            case "week" -> now - 7L * 24 * 3600 * 1000;
            case "month" -> now - 30L * 24 * 3600 * 1000;
            default -> 0L;
        };
    }

    private static int summary(FabricClientCommandSource source, String period) {
        LedgerStore store = DonutLedgerClient.store();
        LedgerStats.Summary s = LedgerStats.compute(store.snapshot(), store.fifo(), periodStart(period));
        source.sendFeedback(Text.literal("=== Donut Ledger 概要 (" + period + ") ==="));
        source.sendFeedback(Text.literal("総収入: " + Formats.money(s.revenue) + " / 総支出: " + Formats.money(s.expense)));
        source.sendFeedback(Text.literal("純利益(FIFO): " + Formats.signedMoney(s.netProfit)));
        source.sendFeedback(Text.literal("AH→AH: " + Formats.signedMoney(s.ahProfit)
            + " | ORDER→AH: " + Formats.signedMoney(s.orderToAhProfit)
            + " | AH→ORDER: " + Formats.signedMoney(s.ahToOrderProfit)
            + " | ORDER→ORDER: " + Formats.signedMoney(s.orderProfit)));
        source.sendFeedback(Text.literal("推定在庫: " + s.currentInventoryQty + "個 (原価 " + Formats.money(s.inventoryCost) + ")"));
        return 1;
    }

    private static int history(FabricClientCommandSource source, int count) {
        List<Transaction> all = DonutLedgerClient.store().snapshot();
        if (all.isEmpty()) {
            source.sendFeedback(Text.literal("[Donut Ledger] 取引履歴はまだありません"));
            return 1;
        }
        source.sendFeedback(Text.literal("=== 取引履歴 (最新 " + Math.min(count, all.size()) + "件) ==="));
        for (int i = all.size() - 1, shown = 0; i >= 0 && shown < count; i--, shown++) {
            Transaction t = all.get(i);
            source.sendFeedback(Text.literal(Formats.shortTime(t.timestamp) + " [" + t.type.label + "] "
                + t.item + " x" + t.quantity + " " + Formats.money(t.total)));
        }
        return 1;
    }

    private static int items(FabricClientCommandSource source, int count) {
        LedgerStore store = DonutLedgerClient.store();
        LedgerStats.Summary s = LedgerStats.compute(store.snapshot(), store.fifo(), 0);
        if (s.items.isEmpty()) {
            source.sendFeedback(Text.literal("[Donut Ledger] アイテム記録はまだありません"));
            return 1;
        }
        source.sendFeedback(Text.literal("=== アイテム別統計 ==="));
        int shown = 0;
        for (LedgerStats.ItemStat st : s.itemsByProfit()) {
            if (shown++ >= count) break;
            source.sendFeedback(Text.literal(st.name + ": 利益 " + Formats.signedMoney(st.realizedProfit)
                + " | 在庫 " + st.currentInventory + "個"));
        }
        return 1;
    }

    private static int export(FabricClientCommandSource source) {
        try {
            Path out = DonutLedgerClient.store().exportCsv();
            source.sendFeedback(Text.literal("[Donut Ledger] CSV出力完了: " + out));
        } catch (IOException e) {
            source.sendFeedback(Text.literal("[Donut Ledger] CSV出力失敗: " + e.getMessage()));
        }
        return 1;
    }

    private static int undo(FabricClientCommandSource source) {
        Transaction removed = DonutLedgerClient.store().removeLast();
        if (removed == null) source.sendFeedback(Text.literal("[Donut Ledger] 取り消せる履歴がありません"));
        else source.sendFeedback(Text.literal("[Donut Ledger] 取消: [" + removed.type.label + "] " + removed.item));
        return 1;
    }

    private static int debug(FabricClientCommandSource source, boolean on) {
        DonutLedgerClient.setDebug(on);
        source.sendFeedback(Text.literal("[Donut Ledger] デバッグモード: " + (on ? "ON" : "OFF")));
        return 1;
    }
}
