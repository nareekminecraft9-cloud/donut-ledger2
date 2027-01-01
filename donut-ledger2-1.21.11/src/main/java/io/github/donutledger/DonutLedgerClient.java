package io.github.donutledger;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class DonutLedgerClient implements ClientModInitializer {
    public static final String MOD_ID = "donutledger";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    private static Path configDir;
    private static LedgerConfig config;
    private static LedgerStore store;
    private static ChatTransactionParser parser;
    private static boolean handlingMessage = false;
    private static boolean sawOrderConfirmScreen = false;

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

        ClientTickEvents.END_CLIENT_TICK.register(DonutLedgerClient::onClientTick);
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

    public static void notifyRecorded(Transaction tx) {
        if (tx == null || config == null || !config.notifyOnRecord) return;
        String label = tx.type != null ? tx.type.label : "ORDER";
        sendLocalChat("[DonutLedger] " + label + ": " + tx.item
            + " x" + tx.quantity + " (" + Formats.money(tx.total) + ")");
    }

    private static void onClientTick(MinecraftClient client) {
        if (client == null || store == null || !isAllowedServer(client)) return;
        Screen screen = client.currentScreen;
        if (screen == null) {
            if (sawOrderConfirmScreen) {
                sawOrderConfirmScreen = false;
                OrderScreenHook.recordPendingOrderIfAny();
            }
            return;
        }

        List<String> lines = extractScreenLines(screen);
        OrderScreenHook.OrderDraft draft = OrderScreenHook.parseConfirmScreen(lines);
        if (draft != null) {
            sawOrderConfirmScreen = true;
            OrderScreenHook.captureFromScreenLines(lines);
        } else if (sawOrderConfirmScreen) {
            sawOrderConfirmScreen = false;
            OrderScreenHook.recordPendingOrderIfAny();
        }
    }

    private static List<String> extractScreenLines(Screen screen) {
        List<String> lines = new ArrayList<>();
        if (screen.getTitle() != null) {
            lines.add(screen.getTitle().getString());
        }
        for (Element child : screen.children()) {
            if (child instanceof ClickableWidget widget && widget.getMessage() != null) {
                lines.add(widget.getMessage().getString());
            }
        }
        return lines;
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
        if (overlay || message == null || store == null || config == null
            || !isAllowedServer(MinecraftClient.getInstance())) {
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
                notifyRecorded(tx);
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


    private static boolean isAllowedServer(MinecraftClient client) {
        if (config == null || config.serverHostContains == null
            || config.serverHostContains.isBlank()) {
            return true;
        }
        if (client == null || client.getCurrentServerEntry() == null
            || client.getCurrentServerEntry().address == null) {
            return false;
        }
        return client.getCurrentServerEntry().address.toLowerCase(java.util.Locale.ROOT)
            .contains(config.serverHostContains.trim().toLowerCase(java.util.Locale.ROOT));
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
