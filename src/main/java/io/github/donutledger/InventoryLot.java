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
