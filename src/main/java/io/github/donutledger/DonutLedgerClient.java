package io.github.donutledger;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;

public class DonutLedgerClient implements ClientModInitializer {
    public static final String MOD_ID = "donutledger";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    private static Path configDir;
    private static LedgerConfig config;
    private static LedgerStore store;
    private static ChatTransactionParser parser;
    private static boolean handlingMessage = false;

    @Override
    public void onInitializeClient() {
        configDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        config = LedgerConfig.load(configDir);
        store = new LedgerStore(configDir);
        store.load();
        parser = createParser(config);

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
        if (configDir == null) {
            configDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        }
        config = LedgerConfig.load(configDir);
        if (store == null) {
            store = new LedgerStore(configDir);
        }
        store.load();
        parser = createParser(config);
    }

    public static void setDebug(boolean enabled) {
        if (config != null) {
            config.debugUnmatched = enabled;
            saveConfig(config, configDir);
        }
    }

    private static ChatTransactionParser createParser(LedgerConfig cfg) {
        try {
            if (cfg != null) {
                Constructor<ChatTransactionParser> c =
                    ChatTransactionParser.class.getConstructor(LedgerConfig.class);
                return c.newInstance(cfg);
            }
        } catch (NoSuchMethodException ignored) {
        } catch (Exception e) {
            LOG.error("ChatTransactionParser(LedgerConfig) の生成に失敗しました", e);
        }

        try {
            Constructor<ChatTransactionParser> c = ChatTransactionParser.class.getConstructor();
            return c.newInstance();
        } catch (Exception e) {
            LOG.error("ChatTransactionParser() の生成に失敗しました", e);
            return null;
        }
    }

    private static void saveConfig(LedgerConfig cfg, Path dir) {
        if (cfg == null) return;
        try {
            if (dir != null) {
                Method withDir = LedgerConfig.class.getMethod("save", Path.class);
                withDir.invoke(cfg, dir);
                return;
            }
        } catch (NoSuchMethodException ignored) {
        } catch (Exception e) {
            LOG.error("設定の保存に失敗しました", e);
            return;
        }
        try {
            Method noArg = LedgerConfig.class.getMethod("save");
            noArg.invoke(cfg);
        } catch (Exception e) {
            LOG.error("設定の保存に失敗しました", e);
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

            if (parser == null) {
                parser = createParser(config);
            }
            if (parser == null) {
                return;
            }

            Transaction tx = parser.parse(plain, System.currentTimeMillis());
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
