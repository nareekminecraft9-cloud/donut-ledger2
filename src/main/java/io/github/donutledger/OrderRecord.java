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
