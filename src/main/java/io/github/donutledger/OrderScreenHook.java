// 画面表示テキスト例から値を抜くヘルパー（Screen描画後やクリック時に呼ぶ）
static OrderDraft parseConfirmScreen(List<String> lines) {
    String item = null;
    int qty = 1;
    double unit = 0.0;
    double total = 0.0;
    double tax = 0.0;

    for (String raw : lines) {
        String s = raw.replaceAll("§[0-9a-fk-orA-FK-OR]", "").replace('\u3000', ' ').trim();
        if (s.startsWith("アイテム")) {
            int idx = s.indexOfAny(new char[]{':', '：'}); // 実装時は自前ヘルパーか正規表現に置換
            item = s.replaceFirst("^アイテム\\s*[:：]\\s*", "").trim();
        } else if (s.startsWith("数量")) {
            qty = parseInt(s.replaceAll("[^0-9]", ""), 1);
        } else if (s.startsWith("価格")) {
            unit = parseMoney(s);
        } else if (s.startsWith("合計")) {
            total = parseMoney(s);
            var m = java.util.regex.Pattern.compile("税\\s*\\+?\\$?\\s*([0-9.,]+\\s*[KMBkmb]?)").matcher(s);
            if (m.find()) tax = parseMoney(m.group(1));
        }
    }
    if (item == null || item.isEmpty()) return null;
    return new OrderDraft(item, qty, unit, total, tax);
}
