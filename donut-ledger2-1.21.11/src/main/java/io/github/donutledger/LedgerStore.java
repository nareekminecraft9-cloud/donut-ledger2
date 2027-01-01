package io.github.donutledger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 取引の履歴。config/donutledger/transactions.json に保存される。 */
public final class LedgerStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<Transaction>>() {
    }.getType();

    private final Path dir;
    private final Path file;
    private final List<Transaction> transactions = new ArrayList<>();
    private long revision = 0L;

    public LedgerStore(Path dir) {
        this.dir = dir;
        this.file = dir.resolve("transactions.json");
    }

    public synchronized void load() {
        transactions.clear();
        revision++;
        if (!Files.exists(file)) return;

        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            List<Transaction> loaded = GSON.fromJson(reader, LIST_TYPE);
            if (loaded != null) {
                for (Transaction t : loaded) {
                    if (t != null && t.type != null) transactions.add(t);
                }
                revision++;
            }
        } catch (Exception e) {
            DonutLedgerClient.LOG.error("取引履歴の読み込みに失敗しました", e);
        }
    }

    public synchronized void add(Transaction transaction) {
        if (transaction == null) return;
        transactions.add(transaction);
        revision++;
        save();
    }

    /** 最後の1件を取り消す。取り消した記録を返す(無ければ null)。 */
    public synchronized Transaction removeLast() {
        if (transactions.isEmpty()) return null;
        Transaction removed = transactions.remove(transactions.size() - 1);
        revision++;
        save();
        return removed;
    }

    public synchronized List<Transaction> snapshot() {
        return new ArrayList<>(transactions);
    }

    public synchronized int size() {
        return transactions.size();
    }

    public synchronized long revision() {
        return revision;
    }

    /** 書き込み途中で壊れないよう、一時ファイルに書いてから、置き換える。 */
    private void save() {
        try {
            Files.createDirectories(dir);
            Path temp = dir.resolve("transactions.json.tmp");
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                GSON.toJson(transactions, LIST_TYPE, writer);
            }
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            DonutLedgerClient.LOG.error("取引履歴の保存に失敗しました", e);
        }
    }

    /** CSVに書き出す。書き出したファイルを返す。 */
    public synchronized Path exportCsv() throws IOException {
        Files.createDirectories(dir);
        Path out = dir.resolve("transactions.csv");

        StringBuilder sb = new StringBuilder();
        sb.append("timestamp,time,type,item,quantity,unit_price,total,signed_amount\n");
        for (Transaction t : transactions) {
            sb.append(t.timestamp).append(',')
                .append(csv(Formats.time(t.timestamp))).append(',')
                .append(t.type.name()).append(',')
                .append(csv(t.item)).append(',')
                .append(t.quantity).append(',')
                .append(String.format(Locale.ROOT, "%.4f", t.unitPrice)).append(',')
                .append(String.format(Locale.ROOT, "%.4f", t.total)).append(',')
                .append(String.format(Locale.ROOT, "%.4f", t.signedAmount())).append('\n');
        }
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
        return out;
    }

    private static String csv(String value) {
        if (value == null) return "";
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
