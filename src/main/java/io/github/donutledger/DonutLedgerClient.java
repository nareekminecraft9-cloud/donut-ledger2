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
 * DonutSMP の、AH・ORDERの取引を、チャットの通知から記録するだけのクライアントMOD。
 * サーバーへ何も送らず、ゲームの操作も行わない(読み取り専用)。
 */
public class DonutLedgerClient implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("donutledger");

    /** 同じ行が、続けて届いたときに、二重に記録しない時間(ミリ秒)。 */
    private static final long DUPLICATE_WINDOW_MS = 500;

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

    @Override
    public void onInitializeClient() {
        dir = FabricLoader.getInstance().getConfigDir().resolve("donutledger");

        config = LedgerConfig.load(dir);
        parser = new ChatTransactionParser(config);
        store = new LedgerStore(dir);
        store.load();

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> onMessage(message, overlay));
        ClientCommandRegistrationCallback.EVENT.register(LedgerCommands::register);

        LOG.info("Donut Ledger を読み込みました(記録済み {} 件)", store.size());
    }

    /** 設定とパターンを、読み込み直す。 */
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
        if (overlay || !onTargetServer()) return;

        String raw = message.getString();
        if (raw.isBlank()) return;

        long now = System.currentTimeMillis();
        if (raw.equals(lastRaw) && now - lastRawTime < DUPLICATE_WINDOW_MS) return;
        lastRaw = raw;
        lastRawTime = now;

        Transaction transaction = parser.parse(raw, now);
        MinecraftClient client = MinecraftClient.getInstance();

        if (transaction == null) {
            if (config.debugUnmatched && raw.contains("$") && client.player != null) {
                client.player.sendMessage(Text.literal("[Ledger 未一致] " + raw), false);
            }
            return;
        }

        store.add(transaction);

        if (config.notifyOnRecord && client.player != null) {
            client.player.sendMessage(Text.literal("[Ledger] " + transaction.type.label + " "
                + transaction.item + " x" + transaction.quantity + " = " + Formats.money(transaction.total)), false);
        }
    }
}
