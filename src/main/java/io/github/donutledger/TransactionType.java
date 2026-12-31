package io.github.donutledger;

/**
 * 取引の種類。
 * sign は手持ち金額の増減方向 (収入 = +1、支出 = -1、変動なし = 0)。
 */
public enum TransactionType {
    AH_BUY("AH購入", -1, "AH"),
    AH_SELL("AH販売", +1, "AH"),
    AH_LISTED("AH出品", 0, "AH"),
    AH_CANCEL("AH出品キャンセル", 0, "AH"),
    ORDER_PLACED("ORDER設置", 0, "ORDER"),
    ORDER_DELIVERY_RECEIVED("ORDER受領(他人納品)", -1, "ORDER"),
    ORDER_COMPLETED("ORDER完了", 0, "ORDER"),
    ORDER_BUY_COMPLETE("ORDER完了(購入)", -1, "ORDER"),
    ORDER_SELL_COMPLETE("ORDER納品(販売)", +1, "ORDER"),
    UNKNOWN("未分類", 0, "UNKNOWN");

    public final String label;
    public final int sign;
    public final String market;

    TransactionType(String label, int sign, String market) {
        this.label = label;
        this.sign = sign;
        this.market = market;
    }

    public boolean isPurchase() {
        return this == AH_BUY || this == ORDER_DELIVERY_RECEIVED || this == ORDER_BUY_COMPLETE;
    }

    public boolean isSale() {
        return this == AH_SELL || this == ORDER_SELL_COMPLETE;
    }

    public boolean isAh() {
        return "AH".equals(market);
    }

    public boolean isOrder() {
        return "ORDER".equals(market);
    }
}
