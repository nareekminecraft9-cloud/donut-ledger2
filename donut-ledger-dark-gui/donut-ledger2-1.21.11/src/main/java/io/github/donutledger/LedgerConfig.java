package io.github.donutledger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 設定。config/donutledger/config.json に保存される。 */
public final class LedgerConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** 接続先のアドレスに、この文字列が含まれるときだけ、記録する。空なら、どのサーバーでも記録する。 */
    public String serverHostContains = "donutsmp";

    /** 記録したときに、チャットで知らせる。 */
    public boolean notifyOnRecord = true;

    /** 「$」を含むのに、どのパターンにも一致しなかった行を、チャットに表示する(パターン調整用)。 */
    public boolean debugUnmatched = false;

    public List<PatternDef> patterns = defaultPatterns();

    public static final class PatternDef {
        public TransactionType type;
        /**
         * 正規表現。名前つきグループ: qty(個数)、item(アイテム名)、unit(単価)、total(合計)。
         * unit と total は、どちらか一方があればよい。qty が無ければ 1 個とみなす。
         */
        public String regex;

        public PatternDef() {
        }

        public PatternDef(TransactionType type, String regex) {
            this.type = type;
            this.regex = regex;
        }
    }

    private static final String MONEY = "[\\d][\\d,]*(?:\\.\\d+)?[KkMmBbTt]?";
    private static final String QTY = "(?:(?<qty>[\\d,]+)\\s*[xX]?\\s+)?";

    /**
     * 既定のパターン。
     * 注意: サーバーの実際のメッセージを確認せずに書いた、推測の値である。
     * 実際の文言と違う場合は、config.json の patterns を、書き換えること。
     * debugUnmatched を true にすると、一致しなかった行を確認できる。
     */
    public static List<PatternDef> defaultPatterns() {
        List<PatternDef> list = new ArrayList<>();

        list.add(new PatternDef(TransactionType.AH_BUY,
            "(?i)you (?:have )?(?:purchased|bought) " + QTY + "(?<item>.+?)(?: from \\S+)? for \\$(?<total>" + MONEY + ")"));

        list.add(new PatternDef(TransactionType.AH_SELL,
            "(?i)\\S+ (?:has )?(?:purchased|bought) your " + QTY + "(?<item>.+?) for \\$(?<total>" + MONEY + ")"));
        list.add(new PatternDef(TransactionType.AH_SELL,
            "(?i)you (?:have )?sold " + QTY + "(?<item>.+?)(?: to \\S+)? for \\$(?<total>" + MONEY + ")"));

        list.add(new PatternDef(TransactionType.ORDER_PLACED,
            "(?i)you (?:have )?(?:placed|created) (?:an? )?(?:buy )?order for " + QTY
                + "(?<item>.+?)(?: at| for) \\$(?<unit>" + MONEY + ")(?: each| per)?"));

        list.add(new PatternDef(TransactionType.ORDER_BUY_COMPLETE,
            "(?i)your order for " + QTY + "(?<item>.+?) (?:was |has been )?(?:filled|completed|fulfilled)"
                + "(?: for \\$(?<total>" + MONEY + "))?"));

        list.add(new PatternDef(TransactionType.ORDER_SELL_COMPLETE,
            "(?i)you (?:have )?(?:filled|fulfilled|completed|delivered) (?:\\S+'s )?order (?:for )?" + QTY
                + "(?<item>.+?) (?:and )?(?:received|earned|got|for) \\$(?<total>" + MONEY + ")"));

        return list;
    }

    public static LedgerConfig load(Path dir) {
        Path file = dir.resolve("config.json");
        LedgerConfig config = null;

        if (Files.exists(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                config = GSON.fromJson(reader, LedgerConfig.class);
            } catch (Exception e) {
                DonutLedgerClient.LOG.error("設定の読み込みに失敗しました。既定値を使います", e);
            }
        }

        if (config == null) config = new LedgerConfig();
        if (config.patterns == null || config.patterns.isEmpty()) config.patterns = defaultPatterns();

        config.save(dir);
        return config;
    }

    public void save(Path dir) {
        try {
            Files.createDirectories(dir);
            try (Writer writer = Files.newBufferedWriter(dir.resolve("config.json"), StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            DonutLedgerClient.LOG.error("設定の保存に失敗しました", e);
        }
    }
}
