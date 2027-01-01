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

/** /ledger コマンド。 */
public final class LedgerCommands {
    private LedgerCommands() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher,
                                CommandRegistryAccess registryAccess) {
        dispatcher.register(ClientCommandManager.literal("ledger")
            .executes(ctx -> openGui(ctx.getSource()))

            .then(ClientCommandManager.literal("gui")
                .executes(ctx -> openGui(ctx.getSource())))

            .then(ClientCommandManager.literal("menu")
                .executes(ctx -> openGui(ctx.getSource())))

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
                    say(ctx.getSource(), "設定を読み込み直しました");
                    return 1;
                }))

            .then(ClientCommandManager.literal("debug")
                .executes(ctx -> debug(ctx.getSource(), !DonutLedgerClient.config().debugUnmatched))
                .then(ClientCommandManager.literal("on").executes(ctx -> debug(ctx.getSource(), true)))
                .then(ClientCommandManager.literal("off").executes(ctx -> debug(ctx.getSource(), false)))));
    }

    private static int openGui(FabricClientCommandSource source) {
        MinecraftClient client = source.getClient();
        client.execute(() -> client.setScreen(
            new LedgerScreen(client.currentScreen, DonutLedgerClient.store(), DonutLedgerClient.config())
        ));
        return 1;
    }

    private static void say(FabricClientCommandSource source, String line) {
        source.sendFeedback(Text.literal(line));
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

    private static String periodLabel(String period) {
        return switch (period.toLowerCase()) {
            case "today" -> "今日";
            case "week" -> "直近7日";
            case "month" -> "直近30日";
            default -> "全期間";
        };
    }

    private static int summary(FabricClientCommandSource source, String period) {
        LedgerStats.Summary s = LedgerStats.compute(DonutLedgerClient.store().snapshot(), periodStart(period));

        say(source, "===== 収支(" + periodLabel(period) + ") =====");
        if (s.total() == 0) {
            say(source, "取引の記録が、ありません");
            return 1;
        }
        say(source, "収入: " + Formats.money(s.income) + "  (AH販売 " + s.ahSales + "件 / ORDER納品 " + s.ordersSold + "件)");
        say(source, "支出: " + Formats.money(s.expense) + "  (AH購入 " + s.ahPurchases + "件 / ORDER購入 " + s.ordersBought + "件)");
        say(source, "純利益: " + Formats.signedMoney(s.net));
        say(source, "アイテム別の利益合計: " + Formats.money(s.profits) + " / 損失合計: " + Formats.money(s.losses));
        say(source, "ORDER設置: " + s.ordersPlaced + "件 (未完了の概算 " + Formats.money(s.pendingOrders) + ")");
        say(source, "取引の数: " + s.total() + "件");
        return 1;
    }

    private static int history(FabricClientCommandSource source, int count) {
        List<Transaction> all = DonutLedgerClient.store().snapshot();
        if (all.isEmpty()) {
            say(source, "取引の記録が、ありません");
            return 1;
        }

        say(source, "===== 取引履歴(新しい順 " + Math.min(count, all.size()) + "件) =====");
        for (int i = all.size() - 1, shown = 0; i >= 0 && shown < count; i--, shown++) {
            Transaction t = all.get(i);
            say(source, Formats.time(t.timestamp) + " [" + t.type.label + "] " + t.item
                + " x" + t.quantity + " @" + Formats.money(t.unitPrice)
                + " = " + Formats.money(t.total)
                + (t.type.sign == 0 ? "" : " (" + Formats.signedMoney(t.signedAmount()) + ")"));
        }
        return 1;
    }

    private static int items(FabricClientCommandSource source, int count) {
        LedgerStats.Summary s = LedgerStats.compute(DonutLedgerClient.store().snapshot(), 0);
        if (s.items.isEmpty()) {
            say(source, "取引の記録が、ありません");
            return 1;
        }

        say(source, "===== アイテム別の損益(影響の大きい順) =====");
        int shown = 0;
        for (LedgerStats.ItemStat item : s.itemsByImpact()) {
            if (shown++ >= count) break;
            say(source, item.name + ": " + Formats.signedMoney(item.net())
                + "  (購入 " + item.boughtQty + "個 平均" + Formats.money(item.averageBuyPrice())
                + " / 販売 " + item.soldQty + "個 平均" + Formats.money(item.averageSellPrice()) + ")");
        }
        return 1;
    }

    private static int export(FabricClientCommandSource source) {
        try {
            Path out = DonutLedgerClient.store().exportCsv();
            say(source, "CSVに書き出しました: " + out);
        } catch (IOException e) {
            say(source, "書き出しに失敗しました: " + e.getMessage());
        }
        return 1;
    }

    private static int undo(FabricClientCommandSource source) {
        Transaction removed = DonutLedgerClient.store().removeLast();
        if (removed == null) {
            say(source, "取り消せる記録が、ありません");
        } else {
            say(source, "取り消しました: [" + removed.type.label + "] " + removed.item
                + " " + Formats.money(removed.total));
        }
        return 1;
    }

    private static int debug(FabricClientCommandSource source, boolean enabled) {
        DonutLedgerClient.setDebug(enabled);
        say(source, "デバッグ表示: " + (enabled ? "ON(「$」を含むのに一致しなかった行を表示します)" : "OFF"));
        return 1;
    }
}
