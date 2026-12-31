package io.github.donutledger;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 1件の取引・通知の記録。
 * JSON互換のため double と BigDecimal の両方を考慮し、Gson でそのまま保存できる構造にする。
 */
public class Transaction {
    public long timestamp;
    public TransactionType type;
    public String item;
    public String itemKey;
    public int quantity;
    public double unitPrice;
    public double total;
    public double tax;
    public String counterparty;
    public double costBasis;
    public double realizedProfit;
    public int shortageQty;
    public String sourceChannel;
    public String destinationChannel;
    public String relatedOrderId;
    public String raw;

    public Transaction() {
    }

    public Transaction(long timestamp, TransactionType type, String item, int quantity,
                       double unitPrice, double total, double tax, String counterparty, String raw) {
        this.timestamp = timestamp;
        this.type = type;
        this.item = ItemNormalizer.displayName(item);
        this.itemKey = ItemNormalizer.key(this.item);
        this.quantity = Math.max(1, quantity);
        this.unitPrice = unitPrice;
        this.total = total;
        this.tax = Math.max(0, tax);
        this.counterparty = counterparty == null ? "" : counterparty.trim();
        this.raw = raw == null ? "" : raw;
        this.sourceChannel = "UNKNOWN";
        this.destinationChannel = "UNKNOWN";
    }

    public BigDecimal totalDecimal() {
        return BigDecimal.valueOf(total).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    public double signedAmount() {
        if (type == null) return 0;
        if (type == TransactionType.AH_LISTED && tax > 0) return -tax;
        return type.sign * total;
    }

    public void ensureDefaults() {
        if (item == null || item.isBlank()) item = "不明";
        if (itemKey == null || itemKey.isBlank()) itemKey = ItemNormalizer.key(item);
        if (quantity < 1) quantity = 1;
        if (sourceChannel == null) sourceChannel = "UNKNOWN";
        if (destinationChannel == null) destinationChannel = "UNKNOWN";
        if (counterparty == null) counterparty = "";
        if (raw == null) raw = "";
    }
}
