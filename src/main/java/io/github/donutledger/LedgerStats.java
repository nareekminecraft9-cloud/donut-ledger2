package io.github.donutledger;

import java.util.*;

/** 期間別・全体・アイテム別の統計計算。 */
public final class LedgerStats {
    private LedgerStats() {
    }

    public static final class ItemStat {
        public final String itemKey;
        public String name;
        public long boughtQty;
        public double boughtTotal;
        public long soldQty;
        public double soldTotal;
        public double realizedProfit;
        public long currentInventory;
        public double inventoryCost;

        ItemStat(String itemKey, String name) {
            this.itemKey = itemKey;
            this.name = name;
        }

        public double netProfit() {
            return realizedProfit;
        }

        public double averageBuyPrice() {
            return boughtQty == 0 ? 0 : boughtTotal / boughtQty;
        }

        public double averageSellPrice() {
            return soldQty == 0 ? 0 : soldTotal / soldQty;
        }
    }

    public static final class Summary {
        public double revenue;
        public double expense;
        public double netProfit;
        public double ahProfit;
        public double orderProfit;
        public double orderToAhProfit;
        public double ahToOrderProfit;
        public int totalTransactions;
        public long totalItemsBought;
        public long totalItemsSold;
        public long currentInventoryQty;
        public double inventoryCost;
        public int pendingOrders;
        public int activeAhListings;
        public final Map<String, ItemStat> items = new LinkedHashMap<>();

        public List<ItemStat> itemsByProfit() {
            List<ItemStat> list = new ArrayList<>(items.values());
            list.sort(Comparator.comparingDouble((ItemStat i) -> Math.abs(i.realizedProfit)).reversed());
            return list;
        }
    }

    public static Summary compute(List<Transaction> all, FifoEngine.Result fifo, long fromMillis) {
        Summary s = new Summary();
        for (Transaction t : all) {
            if (t == null || t.type == null || t.timestamp < fromMillis) continue;
            t.ensureDefaults();
            s.totalTransactions++;

            ItemStat st = s.items.computeIfAbsent(t.itemKey, k -> new ItemStat(k, t.item));
            if (t.type.isPurchase()) {
                s.expense += t.total;
                s.totalItemsBought += t.quantity;
                st.boughtQty += t.quantity;
                st.boughtTotal += t.total;
            } else if (t.type.isSale()) {
                s.revenue += t.total;
                s.totalItemsSold += t.quantity;
                st.soldQty += t.quantity;
                st.soldTotal += t.total;
                st.realizedProfit += t.realizedProfit;

                if ("AH".equals(t.sourceChannel) && "AH".equals(t.destinationChannel)) s.ahProfit += t.realizedProfit;
                else if ("ORDER".equals(t.sourceChannel) && "ORDER".equals(t.destinationChannel)) s.orderProfit += t.realizedProfit;
                else if ("ORDER".equals(t.sourceChannel) && "AH".equals(t.destinationChannel)) s.orderToAhProfit += t.realizedProfit;
                else if ("AH".equals(t.sourceChannel) && "ORDER".equals(t.destinationChannel)) s.ahToOrderProfit += t.realizedProfit;
            }
        }

        for (InventoryLot lot : fifo.activeLots) {
            ItemStat st = s.items.computeIfAbsent(lot.itemKey, k -> new ItemStat(k, lot.item));
            st.currentInventory += lot.remainingQty;
            st.inventoryCost += lot.unitCost * lot.remainingQty;
        }

        s.netProfit = s.ahProfit + s.orderProfit + s.orderToAhProfit + s.ahToOrderProfit;
        s.currentInventoryQty = fifo.currentInventoryQty;
        s.inventoryCost = fifo.inventoryCost.doubleValue();
        s.pendingOrders = fifo.pendingOrdersCount;
        s.activeAhListings = fifo.activeAhListingsCount;
        return s;
    }
}
