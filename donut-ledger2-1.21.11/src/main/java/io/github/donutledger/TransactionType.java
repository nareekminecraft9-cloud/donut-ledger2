package io.github.donutledger;

/** 取引の種類。sign は、手持ちの金額の増減の向き(収入 = +1、支出 = -1、変動なし = 0)。 */
public enum TransactionType {
    /** AHで買った(支出)。 */
    AH_BUY("AH購入", -1),
    /** AHで売れた(収入)。 */
    AH_SELL("AH販売", +1),
    /** ORDERを出した。代金は、完了するまで確定しないので、損益には、含めない。 */
    ORDER_PLACED("ORDER設置", 0),
    /** 自分のORDERが、満たされた(支出)。 */
    ORDER_BUY_COMPLETE("ORDER完了(購入)", -1),
    /** 他人のORDERを、自分が満たした(収入)。 */
    ORDER_SELL_COMPLETE("ORDER完了(納品)", +1);

    public final String label;
    public final int sign;

    TransactionType(String label, int sign) {
        this.label = label;
        this.sign = sign;
    }
}
