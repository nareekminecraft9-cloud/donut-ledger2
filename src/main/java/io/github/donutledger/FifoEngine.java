package io.github.donutledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AH・ORDER をまたぐ FIFO 原価計算エンジン。
 * 取引履歴を時系列で再計算し、在庫ロット・4経路の実現利益・Active Orders を整合させる。
 */
public final class FifoEngine {
    public static final class Result {
        public final List<InventoryLot> activeLots = new ArrayList<>();
        public final List<OrderRecord> orders = new ArrayList<>();
        public final Map<Long, Double> realizedProfitByTimestamp = new HashMap<>();
        public final Map<Long, Double> costBasisByTimestamp = new HashMap<>();
        public final Map<Long, Integer> shortageQtyByTimestamp = new HashMap<>();
        public final Map<Long, String> sourceChannelByTimestamp = new HashMap<>();
        public final Map<Long, String> destinationChannelByTimestamp = new HashMap<>();
        public final Map<Long, String> relatedOrderIdByTimestamp = new HashMap<>();
        public BigDecimal ahToAhProfit = BigDecimal.ZERO;
        public BigDecimal ahToOrderProfit = BigDecimal.ZERO;
        public BigDecimal orderToAhProfit = BigDecimal.ZERO;
        public BigDecimal orderToOrderProfit = BigDecimal.ZERO;
        public BigDecimal totalRealizedProfit = BigDecimal.ZERO;
        public BigDecimal inventoryCost = BigDecimal.ZERO;
        public long currentInventoryQty = 0;
        public int pendingOrdersCount = 0;
        public int activeAhListingsCount = 0;
    }

    private FifoEngine() {
    }

    public static Result recalculate(List<Transaction> transactions) {
        Result res = new Result();
        if (transactions == null || transactions.isEmpty()) {
            return res;
        }

        Map<String, Deque<InventoryLot>> lotQueues = new HashMap<>();
        List<OrderRecord> orderList = new ArrayList<>();

        List<Transaction> sorted = new ArrayList<>(transactions);
        sorted.sort(Comparator.comparingLong(t -> t.timestamp));

        int orderSeq = 1;
        for (Transaction t : sorted) {
            if (t == null || t.type == null) continue;

            String itemName = (t.item == null || t.item.isBlank()) ? "不明" : t.item;
            String itemKey = ItemNormalizer.key(itemName);
            int qty = Math.max(0, t.quantity);
            double total = Math.max(0.0, t.total);
            double unitPrice = Math.max(0.0, t.unitPrice);

            res.costBasisByTimestamp.put(t.timestamp, 0.0);
            res.realizedProfitByTimestamp.put(t.timestamp, 0.0);
            res.shortageQtyByTimestamp.put(t.timestamp, 0);

            switch (t.type) {
                case AH_BUY -> {
                    res.sourceChannelByTimestamp.put(t.timestamp, "AH");
                    res.destinationChannelByTimestamp.put(t.timestamp, "INVENTORY");
                    if (qty > 0) {
                        double unit = total > 0 ? total / qty : unitPrice;
                        InventoryLot lot = new InventoryLot(t.timestamp, itemName, itemKey, "AH", qty, unit);
                        lotQueues.computeIfAbsent(itemKey, k -> new ArrayDeque<>()).addLast(lot);
                    }
                }
                case ORDER_PLACED -> {
                    String oid = "ORD-" + (orderSeq++);
                    OrderRecord order = new OrderRecord(oid, itemName, Math.max(1, qty), unitPrice, t.timestamp);
                    orderList.add(order);
                    res.relatedOrderIdByTimestamp.put(t.timestamp, oid);
                }
                case ORDER_BUY_COMPLETE -> {
                    res.sourceChannelByTimestamp.put(t.timestamp, "ORDER");
                    res.destinationChannelByTimestamp.put(t.timestamp, "INVENTORY");
                    OrderRecord matched = findOpenOrder(orderList, itemKey);
                    double unit = (qty > 0 && total > 0)
                        ? total / qty
                        : (matched != null ? matched.unitPrice : unitPrice);
                    double paid = total > 0 ? total : unit * qty;
                    if (matched != null && qty > 0) {
                        matched.addDelivery(t.timestamp, "", qty, paid, t.raw);
                        res.relatedOrderIdByTimestamp.put(t.timestamp, matched.id);
                    }
                    if (qty > 0 && paid > 0) {
                        InventoryLot lot = new InventoryLot(t.timestamp, itemName, itemKey, "ORDER", qty, paid / qty);
                        lotQueues.computeIfAbsent(itemKey, k -> new ArrayDeque<>()).addLast(lot);
                    }
                }
                case AH_SELL -> {
                    res.destinationChannelByTimestamp.put(t.timestamp, "AH");
                    res.activeAhListingsCount = Math.max(0, res.activeAhListingsCount - 1);
                    applyFifoSale(t, itemKey, qty, total, "AH", lotQueues, res);
                }
                case ORDER_SELL_COMPLETE -> {
                    res.destinationChannelByTimestamp.put(t.timestamp, "ORDER");
                    applyFifoSale(t, itemKey, qty, total, "ORDER", lotQueues, res);
                }
            }
        }

        for (Deque<InventoryLot> q : lotQueues.values()) {
            for (InventoryLot lot : q) {
                if (lot.remainingQty > 0) {
                    res.activeLots.add(lot);
                    res.currentInventoryQty += lot.remainingQty;
                    res.inventoryCost = res.inventoryCost.add(
                        BigDecimal.valueOf(lot.unitCost).multiply(BigDecimal.valueOf(lot.remainingQty))
                    );
                }
            }
        }

        res.orders.addAll(orderList);
        for (OrderRecord o : orderList) {
            if (o.status != OrderRecord.Status.COMPLETED) {
                res.pendingOrdersCount++;
            }
        }

        res.inventoryCost = res.inventoryCost.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        return res;
    }

    private static OrderRecord findOpenOrder(List<OrderRecord> orders, String itemKey) {
        for (OrderRecord o : orders) {
            if (o.status != OrderRecord.Status.COMPLETED && itemKey.equals(o.itemKey)) {
                return o;
            }
        }
        return null;
    }

    private static void applyFifoSale(Transaction sale, String itemKey, int qty, double total,
                                      String destChannel, Map<String, Deque<InventoryLot>> lotQueues,
                                      Result res) {
        Deque<InventoryLot> q = lotQueues.get(itemKey);
        int need = qty;
        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal saleRevenueTotal = BigDecimal.valueOf(total);
        BigDecimal unitRevenue = qty > 0
            ? saleRevenueTotal.divide(BigDecimal.valueOf(qty), 6, RoundingMode.HALF_UP)
            : BigDecimal.ZERO;

        Set<String> sourcesUsed = new LinkedHashSet<>();

        while (need > 0 && q != null && !q.isEmpty()) {
            InventoryLot head = q.peekFirst();
            int take = Math.min(need, head.remainingQty);
            BigDecimal lotCost = BigDecimal.valueOf(head.unitCost).multiply(BigDecimal.valueOf(take));
            BigDecimal lotRev = unitRevenue.multiply(BigDecimal.valueOf(take));
            BigDecimal lotProfit = lotRev.subtract(lotCost);

            totalCost = totalCost.add(lotCost);
            sourcesUsed.add(head.source);

            if ("AH".equals(head.source) && "AH".equals(destChannel)) {
                res.ahToAhProfit = res.ahToAhProfit.add(lotProfit);
            } else if ("AH".equals(head.source) && "ORDER".equals(destChannel)) {
                res.ahToOrderProfit = res.ahToOrderProfit.add(lotProfit);
            } else if ("ORDER".equals(head.source) && "AH".equals(destChannel)) {
                res.orderToAhProfit = res.orderToAhProfit.add(lotProfit);
            } else if ("ORDER".equals(head.source) && "ORDER".equals(destChannel)) {
                res.orderToOrderProfit = res.orderToOrderProfit.add(lotProfit);
            }

            head.remainingQty -= take;
            need -= take;
            if (head.remainingQty <= 0) {
                q.pollFirst();
            }
        }

        res.shortageQtyByTimestamp.put(sale.timestamp, need);
        int matchedQty = qty - need;
        double costBasis = totalCost.setScale(4, RoundingMode.HALF_UP).doubleValue();
        res.costBasisByTimestamp.put(sale.timestamp, costBasis);

        if (matchedQty > 0) {
            BigDecimal matchedRevenue = unitRevenue.multiply(BigDecimal.valueOf(matchedQty));
            BigDecimal realized = matchedRevenue.subtract(totalCost).setScale(4, RoundingMode.HALF_UP);
            res.realizedProfitByTimestamp.put(sale.timestamp, realized.doubleValue());
            res.totalRealizedProfit = res.totalRealizedProfit.add(realized);
        }

        String sourceChannel;
        if (sourcesUsed.isEmpty()) {
            sourceChannel = "UNKNOWN";
        } else if (sourcesUsed.size() == 1) {
            sourceChannel = sourcesUsed.iterator().next();
        } else {
            sourceChannel = "MIXED";
        }
        res.sourceChannelByTimestamp.put(sale.timestamp, sourceChannel);
    }
}
