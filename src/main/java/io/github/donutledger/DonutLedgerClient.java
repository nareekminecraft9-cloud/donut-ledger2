package io.github.donutledger;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

public class DonutLedgerClient implements ClientModInitializer {
    public static final String MOD_ID = "donutledger";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    private static LedgerConfig config;
    private static LedgerStore store;
    private static boolean handlingMessage = false;

    @Override
    public void onInitializeClient() {
        Path configDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        config = LedgerConfig.load(configDir);
        store = new LedgerStore(configDir);
        store.load();

        ClientCommandRegistrationCallback.EVENT.register(LedgerCommands::register);

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> onMessage(message, overlay));
        ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, receptionTimestamp) ->
            onMessage(message, false));
    }

    public static LedgerConfig config() {
        return config;
    }

    public static LedgerStore store() {
        return store;
    }

    public static void reload() {
        Path configDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        config = LedgerConfig.load(configDir);
        if (store == null) {
            store = new LedgerStore(configDir);
        }
        store.load();
    }

    public static void setDebug(boolean enabled) {
        if (config != null) {
            config.debugUnmatched = enabled;
            config.save();
        }
    }

    private static void onMessage(Text message, boolean overlay) {
        if (overlay || message == null || store == null || config == null) {
            return;
        }
        if (handlingMessage) {
            return;
        }

        handlingMessage = true;
        try {
            String plain = message.getString();
            if (plain == null || plain.isBlank()) {
                return;
            }

            Transaction tx = ChatTransactionParser.parse(plain, System.currentTimeMillis());
            if (tx != null) {
                store.add(tx);
                if (config.notifyOnRecord) {
                    sendLocalChat("[DonutLedger] " + tx.type.label + ": " + tx.item
                        + " x" + tx.quantity + " (" + Formats.money(tx.total) + ")");
                }
                return;
            }

            if (config.debugUnmatched && plain.contains("$")) {
                sendLocalChat("[DonutLedger DEBUG] 未一致: " + plain);
            }
        } catch (Exception e) {
            LOG.error("チャット解析中にエラーが発生しました", e);
        } finally {
            handlingMessage = false;
        }
    }

    private static void sendLocalChat(String text) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) {
            return;
        }
        client.execute(() -> {
            if (client.inGameHud != null) {
                client.inGameHud.getChatHud().addMessage(Text.literal(text));
            }
        });
    }
}
