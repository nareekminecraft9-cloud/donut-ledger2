package io.github.donutledger;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Locale;

/**
 * DonutSMP 専用の AH・ORDER 取引記録 MOD（読み取り専用）。
 */
public class DonutLedgerClient implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("donutledger");
    private static final long DUPLICATE_WINDOW_MS = 800;

    private static Path dir;
    private static LedgerConfig config;
    private static LedgerStore store;
    private static ChatTransactionParser parser;

    private static String lastRaw = "";
    private static long lastRawTime = 0;

    public static LedgerConfig config() {
        return config;
    }

    public static LedgerStore store() {
        return store;
    }

    public static void saveConfig() {
        if (config != null && dir != null) config.save(dir);
    }

    @Override
    public void onInitializeClient() {
        dir = FabricLoader.getInstance().getConfigDir().resolve("donutledger");
        config = LedgerConfig.load(dir);
        parser = new ChatTransactionParser(config);
        store = new LedgerStore(dir);
        store.load();

        ClientReceiveMessageEvents.GAME.register(DonutLedgerClient::onMessage);
        ClientCommandRegistrationCallback.EVENT.register(LedgerCommands::register);
        LOG.info("Donut Ledger v2.0.0 を読み込みました (取引 {} 件)", store.size());
    }

    public static void reload() {
        config = LedgerConfig.load(dir);
        parser = new ChatTransactionParser(config);
    }

    public static void setDebug(boolean enabled) {
        config.debugUnmatched = enabled;
        config.save(dir);
    }

    private static boolean onTargetServer() {
        String needle = config.serverHostContains;
        if (needle == null || needle.isBlank()) return true;
        ServerInfo info = MinecraftClient.getInstance().getCurrentServerEntry();
        return info != null && info.address != null
            && info.address.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    private static void onMessage(Text message, boolean overlay) {
        if (overlay || !config.autoTracking || !onTargetServer()) return;

        String raw = ChatTransactionParser.stripColors(message.getString());
        if (raw.isBlank()) return;

        long now = System.currentTimeMillis();
        if (raw.equals(lastRaw) && now - lastRawTime < DUPLICATE_WINDOW_MS) return;
        lastRaw = raw;
        lastRawTime = now;

        Transaction tx = parser.parse(raw, now);
        MinecraftClient client = MinecraftClient.getInstance();

        if (tx == null) {
            if (config.debugUnmatched && (raw.contains("$") || raw.contains("注文") || raw.contains("配達"))
                && client.player != null) {
                client.player.sendMessage(Text.literal("[Ledger 未一致] " + raw), false);
            }
            return;
        }

        store.add(tx);

        if (config.notifyOnRecord && client.player != null) {
            client.player.sendMessage(Text.literal("[Ledger] " + tx.type.label + " "
                + tx.item + " x" + tx.quantity
                + (tx.total > 0 ? " = " + Formats.money(tx.total) : "")), false);
        }
    }
}
