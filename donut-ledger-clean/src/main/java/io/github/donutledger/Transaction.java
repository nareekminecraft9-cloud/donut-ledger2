package io.github.donutledger;

/** 1件の取引の記録。JSONに、そのまま保存される。 */
public class Transaction {
    /** 記録した時刻(エポックミリ秒)。 */
    public long timestamp;
    public TransactionType type;
    public String item;
    public int quantity;
    /** 1個あたりの単価。 */
    public double unitPrice;
    /** 合計金額。 */
    public double total;
    /** 元になったチャットの行。パターンの調整や、確認に使う。 */
    public String raw;

    public Transaction() {
    }

    public Transaction(long timestamp, TransactionType type, String item, int quantity,
                       double unitPrice, double total, String raw) {
        this.timestamp = timestamp;
        this.type = type;
        this.item = item;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.total = total;
        this.raw = raw;
    }

    /** 手持ちの金額への影響(収入は正、支出は負、ORDER設置は0)。 */
    public double signedAmount() {
        return type == null ? 0 : type.sign * total;
    }
}
