package io.github.donutledger;

import java.util.Locale;

/** アイテム名の表示名整形と集計キー生成。 */
public final class ItemNormalizer {
    private ItemNormalizer() {
    }

    public static String displayName(String raw) {
        if (raw == null) return "不明";
        String cleaned = raw.replaceAll("§[0-9a-fk-orA-FK-OR]", "")
            .replaceAll("\\s+", " ")
            .trim();
        return cleaned.isEmpty() ? "不明" : cleaned;
    }

    public static String key(String displayName) {
        return displayName(displayName).toLowerCase(Locale.ROOT);
    }
}
