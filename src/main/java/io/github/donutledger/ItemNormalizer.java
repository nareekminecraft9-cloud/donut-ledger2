package io.github.donutledger;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * DonutSMP の日本語・英語混在アイテム名を正規化し、
 * AH と ORDER をまたぐ FIFO 原価計算で同一アイテムを紐付ける。
 */
public final class ItemNormalizer {
    private static final Map<String, String> ALIASES = new HashMap<>();

    static {
        // 実チャットで確認されたアイテムおよび主要アイテムの対応表
        alias("obsidian", "黒曜石");
        alias("piglin head", "ピグリンの頭");
        alias("wheat seed", "wheat seeds", "小麦の種");
        alias("oak sign", "oak signs", "オークの看板");
        alias("ender pearl", "ender pearls", "エンダーパール");
        alias("acacia door", "acacia doors", "アカシアのドア");
        alias("elytra", "エリトラ");
        alias("netherite ingot", "ネザライトインゴット");
        alias("diamond", "diamonds", "ダイヤモンド");
        alias("emerald", "emeralds", "エメラルド");
        alias("gold ingot", "金インゴット");
        alias("iron ingot", "鉄インゴット");
        alias("ancient debris", "古代のがれき");
        alias("nether star", "ネザースター");
        alias("totem of undying", "不死のトーテム");
        alias("shulker box", "シュルカーボックス");
        alias("beacon", "ビーコン");
        alias("golden apple", "golden apples", "金のリンゴ");
        alias("enchanted golden apple", "エンチャントされた金のリンゴ");
        alias("experience bottle", "bottle o' enchanting", "エンチャントの瓶");
        alias("spawner", "スポナー");
        alias("blaze rod", "blaze rods", "ブレイズロッド");
        alias("end crystal", "end crystals", "エンドクリスタル");
        alias("crying obsidian", "泣く黒曜石");
    }

    private ItemNormalizer() {
    }

    private static void alias(String canonical, String... variants) {
        String key = baseClean(canonical);
        ALIASES.put(key, key);
        for (String v : variants) {
            ALIASES.put(baseClean(v), key);
        }
    }

    private static String baseClean(String raw) {
        if (raw == null) return "不明";
        return raw.replaceAll("§[0-9a-fk-orA-FK-OR]", "")
            .replaceAll("\s+", " ")
            .replaceAll("^["'\[(]+|["'\])!.,:;！。、：；]+$", "")
            .trim()
            .toLowerCase(Locale.ROOT);
    }

    public static String displayName(String raw) {
        if (raw == null) return "不明";
        String cleaned = raw.replaceAll("§[0-9a-fk-orA-FK-OR]", "")
            .replaceAll("\s+", " ")
            .replaceAll("^["'\[(]+|["'\])!.,:;！。、：；]+$", "")
            .trim();
        return cleaned.isEmpty() ? "不明" : cleaned;
    }

    public static String key(String raw) {
        String clean = baseClean(raw);
        if (clean.isEmpty() || clean.equals("不明")) return "unknown";
        String mapped = ALIASES.get(clean);
        if (mapped != null) return mapped;
        // 英語の単純な複数形 s を吸収して再検索
        if (clean.endsWith("s") && clean.length() > 3) {
            String singular = clean.substring(0, clean.length() - 1);
            String m2 = ALIASES.get(singular);
            if (m2 != null) return m2;
            return singular;
        }
        return clean;
    }
}
