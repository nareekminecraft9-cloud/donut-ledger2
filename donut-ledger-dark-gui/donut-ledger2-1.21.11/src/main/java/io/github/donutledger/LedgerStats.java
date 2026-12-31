package io.github.donutledger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 収支と利益の集計。 */
public final class LedgerStats {
    private LedgerStats() {
    }

    public static final class ItemStat {
        public final String name;
        public long boughtQty;
        public double boughtTotal;
        public long soldQty;
        public double soldTotal;

        ItemStat(String name) {
            this.name = name;
        }

        /** このアイテムの損益(売上 - 購入)。 */
        public double net() {
            return soldTotal - boughtTotal;
        }

        public double averageBuyPrice() {
            return boughtQty == 0 ? 0 : boughtTotal / boughtQty;
        }

        public double averageSellPrice() {
            return soldQty == 0 ? 0 : soldTotal / soldQty;
        }
    }

    public static final class Summary {
        public double income;
        public double expense;
        /** 純利益(収入 - 支出)。 */
        public double net;
        /** 損失額: 損益がマイナスのアイテムの、マイナス分の合計。 */
        public double losses;
        /** 利益額: 損益がプラスのアイテムの、プラス分の合計。 */
        public double profits;
        public int ahPurchases;
        public int ahSales;
        public int ordersPlaced;
        public int ordersBought;
        public int ordersSold;
        /** まだ完了していないORDERの、概算(設置した金額 - 完了した購入額)。 */
        public double pendingOrders;
        public final Map<String, ItemStat> items = new LinkedHashMap<>();

        public int total() {
            return ahPurchases + ahSales + ordersPlaced + ordersBought + ordersSold;
        }

        /** 損益の絶対値が大きい順。 */
        public List<ItemStat> itemsByImpact() {
            List<ItemStat> list = new ArrayList<>(items.values());
            list.sort(Comparator.comparingDouble((ItemStat i) -> Math.abs(i.net())).reversed());
            return list;
        }
    }

    /** fromMillis 以降の取引を集計する(0 なら、すべて)。 */
    public static Summary compute(List<Transaction> all, long fromMillis) {
        Summary s = new Summary();
        double placed = 0;
        double completedBuy = 0;

        for (Transaction t : all) {
            if (t == null || t.type == null || t.timestamp < fromMillis) continue;

            ItemStat item = s.items.computeIfAbsent(t.item == null ? "不明" : t.item, ItemStat::new);

            switch (t.type) {
                case AH_BUY -> {
                    s.expense += t.total;
                    s.ahPurchases++;
                    item.boughtQty += t.quantity;
                    item.boughtTotal += t.total;
                }
                case AH_SELL -> {
                    s.income += t.total;
                    s.ahSales++;
                    item.soldQty += t.quantity;
                    item.soldTotal += t.total;
                }
                case ORDER_PLACED -> {
                    s.ordersPlaced++;
                    placed += t.total;
                }
                case ORDER_BUY_COMPLETE -> {
                    s.expense += t.total;
                    s.ordersBought++;
                    completedBuy += t.total;
                    item.boughtQty += t.quantity;
                    item.boughtTotal += t.total;
                }
                case ORDER_SELL_COMPLETE -> {
                    s.income += t.total;
                    s.ordersSold++;
                    item.soldQty += t.quantity;
                    item.soldTotal += t.total;
                }
            }
        }

        s.net = s.income - s.expense;
        for (ItemStat item : s.items.values()) {
            double net = item.net();
            if (net < 0) s.losses += -net;
            else s.profits += net;
        }
        s.pendingOrders = Math.max(0, placed - completedBuy);
        return s;
    }
}
