package io.github.donutledger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

/** 設定。config/donutledger/config.json に保存される。 */
public final class LedgerConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public boolean autoTracking = true;
    public String serverHostContains = "donutsmp";
    public boolean notifyOnRecord = true;
    public boolean debugUnmatched = false;
    public boolean logUnmatchedToFile = true;
    public List<PatternDef> patterns = defaultPatterns();

    public static final class PatternDef {
        public TransactionType type;
        public String regex;

        public PatternDef() {
        }

        public PatternDef(TransactionType type, String regex) {
            this.type = type;
            this.regex = regex;
        }
    }

    private static final String MONEY = "[\\d][\\d,]*(?:\\.\\d+)?[KkMmBbTt]?";
    private static final String NUM = "[\\d,]+";
    private static final String PLAYER = "[\\.A-Za-z0-9_]+";

    public static List<PatternDef> defaultPatterns() {
        List<PatternDef> list = new ArrayList<>();
        list.add(new PatternDef(TransactionType.AH_SELL,
            "^(?<player>" + PLAYER + ")\\s*があなたの\\s*(?<item>.+?)\\s*を\\s*[$＄]\\s*(?<total>" + MONEY + ")\\s*で購入しました"));
        list.add(new PatternDef(TransactionType.AH_LISTED,
            "^(?<qty>" + NUM + ")\\s*個の\\s*(?<item>.+?)\\s*を\\s*[$＄]\\s*(?<total>" + MONEY + ")\\s*で出品しました(?:\\s*[\\(（]税\\s*\\+?\\s*[$＄]\\s*(?<tax>" + MONEY + ")[\\)）])?"));
        list.add(new PatternDef(TransactionType.AH_BUY,
            "^(?<qty>" + NUM + ")\\s*個の\\s*(?<item>.+?)\\s*を\\s*[$＄]\\s*(?<total>" + MONEY + ")\\s*で購入しました"));
        list.add(new PatternDef(TransactionType.ORDER_PLACED,
            "^注文を出しました\\s*[:：]\\s*(?<qty>" + NUM + ")\\s*(?:個(?:の)?\\s*)?(?<item>.+)$"));
        list.add(new PatternDef(TransactionType.ORDER_SELL_COMPLETE,
            "^(?<item>.+?)\\s*を\\s*(?<qty>" + NUM + ")\\s*個配達し[、,]\\s*[$＄]\\s*(?<total>" + MONEY + ")\\s*を受け取りました"));
        list.add(new PatternDef(TransactionType.ORDER_DELIVERY_RECEIVED,
            "^(?<player>" + PLAYER + ")\\s*が\\s*(?<item>.+?)\\s*を\\s*(?<qty>" + NUM + ")\\s*個配達しました"));
        list.add(new PatternDef(TransactionType.ORDER_COMPLETED,
            "^(?<item>.+?)\\s*の注文が完了しました[！!]?"));
        return list;
    }

    public static LedgerConfig load(Path dir) {
        Path file = dir.resolve("config.json");
        LedgerConfig config = null;

        if (Files.exists(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                config = GSON.fromJson(reader, LedgerConfig.class);
            } catch (Exception e) {
                DonutLedgerClient.LOG.error("config.json の読み込みに失敗しました。バックアップを作成し既定値を使用します", e);
                backupCorrupted(file);
            }
        }

        if (config == null) config = new LedgerConfig();
        if (config.patterns == null || config.patterns.isEmpty()) config.patterns = defaultPatterns();

        config.save(dir);
        return config;
    }

    private static void backupCorrupted(Path file) {
        try {
            Path bak = file.resolveSibling("config.json.bak-" + System.currentTimeMillis());
            Files.copy(file, bak, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
    }

    public void save(Path dir) {
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve("config.json.tmp");
            Path file = dir.resolve("config.json");
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            DonutLedgerClient.LOG.error("設定の保存に失敗しました", e);
        }
    }
}
