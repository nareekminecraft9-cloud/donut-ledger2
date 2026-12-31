package io.github.donutledger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.*;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** 取引履歴・在庫・ORDER の永続化ストア。 */
public final class LedgerStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type TX_LIST_TYPE = new TypeToken<List<Transaction>>() {}.getType();

    private final Path dir;
    private final Path txFile;
    private final Path invFile;
    private final Path ordersFile;

    private final List<Transaction> transactions = new ArrayList<>();
    private FifoEngine.Result fifo = new FifoEngine.Result();

    public LedgerStore(Path dir) {
        this.dir = dir;
        this.txFile = dir.resolve("transactions.json");
        this.invFile = dir.resolve("inventory.json");
        this.ordersFile = dir.resolve("orders.json");
    }

    public synchronized void load() {
        transactions.clear();
        if (Files.exists(txFile)) {
            try (Reader reader = Files.newBufferedReader(txFile, StandardCharsets.UTF_8)) {
                List<Transaction> loaded = GSON.fromJson(reader, TX_LIST_TYPE);
                if (loaded != null) {
                    for (Transaction t : loaded) {
                        if (t != null && t.type != null) {
                            t.ensureDefaults();
                            transactions.add(t);
                        }
                    }
                }
            } catch (Exception e) {
                DonutLedgerClient.LOG.error("transactions.json 読み込み失敗。バックアップを作成します", e);
                try {
                    Files.copy(txFile, dir.resolve("transactions.json.bak-" + System.currentTimeMillis()),
                        StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                }
            }
        }
        recalculateAndSaveAll(false);
    }

    public synchronized void add(Transaction tx) {
        tx.ensureDefaults();
        transactions.add(tx);
        recalculateAndSaveAll(true);
    }

    public synchronized Transaction removeLast() {
        if (transactions.isEmpty()) return null;
        Transaction removed = transactions.remove(transactions.size() - 1);
        recalculateAndSaveAll(true);
        return removed;
    }

    public synchronized List<Transaction> snapshot() {
        return new ArrayList<>(transactions);
    }

    public synchronized FifoEngine.Result fifo() {
        return fifo;
    }

    public synchronized int size() {
        return transactions.size();
    }

    private void recalculateAndSaveAll(boolean writeTx) {
        fifo = FifoEngine.recalculate(transactions);
        if (writeTx) atomicWriteJson(txFile, transactions, TX_LIST_TYPE);
        atomicWriteJson(invFile, fifo.activeLots, null);
        atomicWriteJson(ordersFile, fifo.orders, null);
    }

    private void atomicWriteJson(Path target, Object data, Type type) {
        try {
            Files.createDirectories(dir);
            Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                if (type != null) GSON.toJson(data, type, w);
                else GSON.toJson(data, w);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            DonutLedgerClient.LOG.error("保存に失敗しました: {}", target, e);
        }
    }

    public synchronized Path exportCsv() throws IOException {
        Files.createDirectories(dir);
        Path out = dir.resolve("transactions.csv");
        StringBuilder sb = new StringBuilder();
        sb.append("timestamp,time,type,item,quantity,unit_price,total,tax,source,destination,cost_basis,realized_profit,shortage_qty,counterparty\n");
        for (Transaction t : transactions) {
            sb.append(t.timestamp).append(',')
                .append(csv(Formats.time(t.timestamp))).append(',')
                .append(t.type.name()).append(',')
                .append(csv(t.item)).append(',')
                .append(t.quantity).append(',')
                .append(String.format(Locale.ROOT, "%.4f", t.unitPrice)).append(',')
                .append(String.format(Locale.ROOT, "%.4f", t.total)).append(',')
                .append(String.format(Locale.ROOT, "%.4f", t.tax)).append(',')
                .append(csv(t.sourceChannel)).append(',')
                .append(csv(t.destinationChannel)).append(',')
                .append(String.format(Locale.ROOT, "%.4f", t.costBasis)).append(',')
                .append(String.format(Locale.ROOT, "%.4f", t.realizedProfit)).append(',')
                .append(t.shortageQty).append(',')
                .append(csv(t.counterparty)).append('\n');
        }
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
        return out;
    }

    private static String csv(String s) {
        if (s == null) return "";
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
