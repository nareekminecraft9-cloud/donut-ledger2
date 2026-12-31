package io.github.donutledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * AH・ORDER をまたぐ FIFO 原価計算エンジン。
 * 取引履歴を時系列で再計算し、在庫ロット・4経路の実現利益・Active Orders を整合させる。
 */
public final class FifoEngine {
    public static final class Result {
        public final List<InventoryLot> activeLots = new ArrayList<>();
        public final List<OrderRecord> orders = new ArrayList<>();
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
        Map<String, Deque<InventoryLot>> lotQueues = new HashMap<>();
        List<OrderRecord> orderList = new ArrayList<>();

        List<Transaction> sorted = new ArrayList<>(transactions);
        sorted.sort(Comparator.comparingLong(t -> t.timestamp));

        int orderSeq = 1;
        for (Transaction t : sorted) {
            if (t == null || t.type == null) continue;
            t.ensureDefaults();

            t.costBasis = 0;
            t.realizedProfit = 0;
            t.shortageQty = 0;

            switch (t.type) {
                case AH_BUY -> {
                    t.sourceChannel = "AH";
                    t.destinationChannel = "INVENTORY";
                    double unit = t.quantity > 0 ? t.total / t.quantity : t.unitPrice;
                    InventoryLot lot = new InventoryLot(t.timestamp, t.item, t.itemKey, "AH", t.quantity, unit);
                    lotQueues.computeIfAbsent(t.itemKey, k -> new ArrayDeque<>()).addLast(lot);
                }
                case AH_LISTED -> {
                    t.sourceChannel = "INVENTORY";
                    t.destinationChannel = "AH";
                    res.activeAhListingsCount++;
                }
                case AH_CANCEL -> res.activeAhListingsCount = Math.max(0, res.activeAhListingsCount - 1);
                case ORDER_PLACED -> {
                    String oid = "ORD-" + (orderSeq++);
                    OrderRecord order = new OrderRecord(oid, t.item, t.quantity, t.unitPrice, t.timestamp);
                    orderList.add(order);
                    t.relatedOrderId = oid;
                }
                case ORDER_DELIVERY_RECEIVED, ORDER_BUY_COMPLETE -> {
                    t.sourceChannel = "ORDER";
                    t.destinationChannel = "INVENTORY";
                    OrderRecord matched = findOpenOrder(orderList, t.itemKey);
                    double unit = t.quantity > 0 && t.total > 0 ? t.total / t.quantity : (matched != null ? matched.unitPrice : t.unitPrice);
                    double paid = t.total > 0 ? t.total : unit * t.quantity;
                    if (matched != null) {
                        matched.addDelivery(t.timestamp, t.counterparty, t.quantity, paid, t.raw);
                        t.relatedOrderId = matched.id;
                    }
                    if (paid > 0) {
                        InventoryLot lot = new InventoryLot(t.timestamp, t.item, t.itemKey, "ORDER", t.quantity, paid / t.quantity);
                        lotQueues.computeIfAbsent(t.itemKey, k -> new ArrayDeque<>()).addLast(lot);
                    }
                }
                case ORDER_COMPLETED -> {
                    OrderRecord matched = findOpenOrder(orderList, t.itemKey);
                    if (matched != null) {
                        matched.markCompleted(t.timestamp);
                        t.relatedOrderId = matched.id;
                    }
                }
                case AH_SELL -> {
                    t.destinationChannel = "AH";
                    res.activeAhListingsCount = Math.max(0, res.activeAhListingsCount - 1);
                    applyFifoSale(t, "AH", lotQueues, res);
                }
                case ORDER_SELL_COMPLETE -> {
                    t.destinationChannel = "ORDER";
                    applyFifoSale(t, "ORDER", lotQueues, res);
                }
                default -> {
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
            if (o.status != OrderRecord.Status.COMPLETED) res.pendingOrdersCount++;
        }

        res.inventoryCost = res.inventoryCost.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        return res;
    }

    private static OrderRecord findOpenOrder(List<OrderRecord> orders, String itemKey) {
        for (OrderRecord o : orders) {
            if (o.status != OrderRecord.Status.COMPLETED && o.itemKey.equals(itemKey)) {
                return o;
            }
        }
        return null;
    }

    private static void applyFifoSale(Transaction sale, String destChannel,
                                      Map<String, Deque<InventoryLot>> lotQueues, Result res) {
        Deque<InventoryLot> q = lotQueues.get(sale.itemKey);
        int need = sale.quantity;
        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal saleRevenueTotal = BigDecimal.valueOf(sale.total);
        BigDecimal unitRevenue = sale.quantity > 0
            ? saleRevenueTotal.divide(BigDecimal.valueOf(sale.quantity), 6, RoundingMode.HALF_UP)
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

        sale.shortageQty = need;
        int matchedQty = sale.quantity - need;
        sale.costBasis = totalCost.setScale(4, RoundingMode.HALF_UP).doubleValue();

        if (matchedQty > 0) {
            BigDecimal matchedRevenue = unitRevenue.multiply(BigDecimal.valueOf(matchedQty));
            BigDecimal realized = matchedRevenue.subtract(totalCost).setScale(4, RoundingMode.HALF_UP);
            sale.realizedProfit = realized.doubleValue();
            res.totalRealizedProfit = res.totalRealizedProfit.add(realized);
        }

        if (sourcesUsed.isEmpty()) {
            sale.sourceChannel = "UNKNOWN";
        } else if (sourcesUsed.size() == 1) {
            sale.sourceChannel = sourcesUsed.iterator().next();
        } else {
            sale.sourceChannel = "MIXED";
        }
    }
}
```[cite: 65]

### 3. InventoryLot.java
```java
package io.github.donutledger;

/** FIFO原価管理用の1仕入れロット。 */
public class InventoryLot {
    public long timestamp;
    public String item;
    public String itemKey;
    public String source;
    public int originalQty;
    public int remainingQty;
    public double unitCost;
    public double totalCost;

    public InventoryLot() {
    }

    public InventoryLot(long timestamp, String item, String itemKey, String source, int qty, double unitCost) {
        this.timestamp = timestamp;
        this.item = item;
        this.itemKey = itemKey;
        this.source = source == null ? "UNKNOWN" : source;
        this.originalQty = Math.max(1, qty);
        this.remainingQty = this.originalQty;
        this.unitCost = Math.max(0, unitCost);
        this.totalCost = this.unitCost * this.originalQty;
    }
}
```[cite: 66]

### 4. OrderRecord.java
```java
package io.github.donutledger;

import java.util.ArrayList;
import java.util.List;

/** 自分が設置した ORDER の進行状況。 */
public class OrderRecord {
    public enum Status {
        OPEN("進行中"),
        PARTIAL("一部納品"),
        COMPLETED("完了");

        public final String label;

        Status(String label) {
            this.label = label;
        }
    }

    public static class Delivery {
        public long timestamp;
        public String playerName;
        public int quantity;
        public double unitPrice;
        public double totalPaid;
        public String raw;

        public Delivery() {
        }

        public Delivery(long timestamp, String playerName, int quantity, double unitPrice, double totalPaid, String raw) {
            this.timestamp = timestamp;
            this.playerName = playerName == null ? "" : playerName;
            this.quantity = quantity;
            this.unitPrice = unitPrice;
            this.totalPaid = totalPaid;
            this.raw = raw == null ? "" : raw;
        }
    }

    public String id;
    public String item;
    public String itemKey;
    public int orderedQty;
    public int deliveredQty;
    public double unitPrice;
    public long createdAt;
    public long updatedAt;
    public Status status = Status.OPEN;
    public List<Delivery> deliveries = new ArrayList<>();

    public OrderRecord() {
    }

    public OrderRecord(String id, String item, int orderedQty, double unitPrice, long createdAt) {
        this.id = id;
        this.item = ItemNormalizer.displayName(item);
        this.itemKey = ItemNormalizer.key(this.item);
        this.orderedQty = Math.max(1, orderedQty);
        this.deliveredQty = 0;
        this.unitPrice = Math.max(0, unitPrice);
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
        this.status = Status.OPEN;
    }

    public int remainingQty() {
        return Math.max(0, orderedQty - deliveredQty);
    }

    public void addDelivery(long timestamp, String playerName, int qty, double totalPaid, String raw) {
        if (deliveries == null) deliveries = new ArrayList<>();
        double u = qty > 0 ? totalPaid / qty : unitPrice;
        deliveries.add(new Delivery(timestamp, playerName, qty, u, totalPaid, raw));
        deliveredQty += qty;
        updatedAt = timestamp;
        if (deliveredQty >= orderedQty) {
            status = Status.COMPLETED;
        } else if (deliveredQty > 0) {
            status = Status.PARTIAL;
        }
    }

    public void markCompleted(long timestamp) {
        updatedAt = timestamp;
        status = Status.COMPLETED;
    }
}
```[cite: 67]

※ `TransactionType.java` の中身も必要な場合は、そちらもあわせて確認してください（`FifoEngine` と `LedgerStats` で `AH_BUY` / `AH_LISTED` / `AH_CANCEL` / `AH_SELL` / `ORDER_PLACED` / `ORDER_DELIVERY_RECEIVED` / `ORDER_BUY_COMPLETE` / `ORDER_COMPLETED` / `ORDER_SELL_COMPLETE` と `.label` / `.sign` / `.isPurchase()` / `.isSale()` / `.isAh()` / `.isOrder()` が使われています）[cite: 59, 61, 62, 65]。
