package com.sdp.engine.persistence.fact;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 攒批导入一张主键表：一行一行地交进来，攒够行数或者等够时间再作为一批导入。
 * 不为一家企业、一个数据池单独发起一次导入（docs/dev/architecture.md 第 3.4 节、第 3.6 节）。
 *
 * <ul>
 * <li>同一批里既有覆盖也有删除：同一个主键在一批里出现多次时，只保留最后一次操作，
 * 所以结果和“按交进来的顺序一条一条执行”一样，不依赖分析库对同一批里同主键的行的处理顺序。</li>
 * <li>一批封好以后带一个批次号，标签由它生成。导入失败时这一批原样留着，下次用同一个标签重试；
 * 上次其实已经导进去了的，不会重复导入。失败的这批没有成功之前，后面的批不会越过它先导。</li>
 * </ul>
 *
 * <p>什么时候导入由调用方驱动：{@link #upsert}、{@link #delete} 攒够行数时自动导入；
 * 按时间的那一条，调用方定时调 {@link #flushIfDue()}；任务结束前调 {@link #flush()}。
 * 这个类自己不开线程。可以多线程调用。
 */
public final class StreamLoadBatcher {

    private static final String OP_COLUMN = "__op";
    private static final String OP_UPSERT = "0";
    private static final String OP_DELETE = "1";
    private static final String NULL = "\\N";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final StreamLoadClient client;
    private final FactTableSpec table;
    private final Supplier<String> batchNoSupplier;
    private final int maxRows;
    private final long maxDelayNanos;
    private final LongSupplier nanoClock;
    private final List<String> loadColumns;
    private final int keyCount;
    private final int columnCount;

    private Map<List<String>, String[]> pending = new LinkedHashMap<>();
    private long oldestPendingNanos;
    private Sealed sealed;

    /**
     * @param batchNoSupplier 给每一批一个不重复的批次号，一般用雪花标识
     * @param maxRows         攒到多少行就导入
     * @param maxDelay        最早的一行等了多久就导入
     */
    public StreamLoadBatcher(StreamLoadClient client, FactTableSpec table, Supplier<String> batchNoSupplier,
            int maxRows, Duration maxDelay) {
        this(client, table, batchNoSupplier, maxRows, maxDelay, System::nanoTime);
    }

    StreamLoadBatcher(StreamLoadClient client, FactTableSpec table, Supplier<String> batchNoSupplier,
            int maxRows, Duration maxDelay, LongSupplier nanoClock) {
        if (maxRows < 1) {
            throw new IllegalArgumentException("每批的行数至少是 1");
        }
        this.client = client;
        this.table = table;
        this.batchNoSupplier = batchNoSupplier;
        this.maxRows = maxRows;
        this.maxDelayNanos = maxDelay.toNanos();
        this.nanoClock = nanoClock;
        this.keyCount = table.keyColumns().size();
        this.columnCount = table.columns().size();
        this.loadColumns = new ArrayList<>(table.columns());
        this.loadColumns.add(OP_COLUMN);
    }

    /**
     * 新增或覆盖一行。
     *
     * @param values 全部列的值，主键列在前，顺序和 {@link FactTableSpec#columns()} 一致
     */
    public synchronized void upsert(Object... values) {
        if (values.length != columnCount) {
            throw new IllegalArgumentException("应当有 " + columnCount + " 个值，实际是 " + values.length + " 个");
        }
        put(values, OP_UPSERT);
    }

    /**
     * 删除一行。
     *
     * @param keyValues 主键列的值
     */
    public synchronized void delete(Object... keyValues) {
        if (keyValues.length != keyCount) {
            throw new IllegalArgumentException("应当有 " + keyCount + " 个主键值，实际是 " + keyValues.length + " 个");
        }
        Object[] values = new Object[columnCount];
        System.arraycopy(keyValues, 0, values, 0, keyCount);
        for (int i = keyCount; i < columnCount; i++) {
            values[i] = table.deleteFillerOf(table.valueColumns().get(i - keyCount));
        }
        put(values, OP_DELETE);
    }

    /** 最早的一行已经等够时间了就导入。调用方定时调用。 */
    public synchronized void flushIfDue() {
        if (sealed != null || !pending.isEmpty() && nanoClock.getAsLong() - oldestPendingNanos >= maxDelayNanos) {
            flush();
        }
    }

    /**
     * 把攒着的全部导入。导入失败时抛 {@link StreamLoadException}，数据留着，下次调用时用同一个标签重试。
     *
     * @return 这次调用导入成功的批数
     */
    public synchronized int flush() {
        int batches = 0;
        while (true) {
            if (sealed == null) {
                if (pending.isEmpty()) {
                    return batches;
                }
                sealed = seal();
            }
            client.load(table.table(), sealed.label, loadColumns, sealed.data);
            sealed = null;
            batches++;
        }
    }

    /** 还没有导入成功的行数（攒着的，加上封好了但还没成功的那一批）。 */
    public synchronized int pendingRows() {
        return pending.size() + (sealed == null ? 0 : sealed.rows);
    }

    private void put(Object[] values, String op) {
        String[] row = new String[columnCount + 1];
        for (int i = 0; i < columnCount; i++) {
            row[i] = format(values[i]);
        }
        row[columnCount] = op;
        List<String> key = List.of(Arrays.copyOf(row, keyCount));
        if (key.contains(NULL)) {
            throw new IllegalArgumentException("主键列的值不能是空");
        }
        if (pending.isEmpty()) {
            oldestPendingNanos = nanoClock.getAsLong();
        }
        // 同一个主键后来的操作顶掉先前的，并且排到最后
        pending.remove(key);
        pending.put(key, row);
        if (pending.size() >= maxRows) {
            flush();
        }
    }

    private Sealed seal() {
        ByteArrayOutputStream out = new ByteArrayOutputStream(pending.size() * 64);
        for (String[] row : pending.values()) {
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    out.write(StreamLoadClient.COLUMN_SEPARATOR);
                }
                out.writeBytes(row[i].getBytes(StandardCharsets.UTF_8));
            }
            out.write(StreamLoadClient.ROW_DELIMITER);
        }
        Sealed batch = new Sealed(StreamLoadClient.label(table.table(), batchNoSupplier.get()), out.toByteArray(),
                pending.size());
        pending = new LinkedHashMap<>();
        return batch;
    }

    private static String format(Object value) {
        if (value == null) {
            return NULL;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.toPlainString();
        }
        if (value instanceof Number || value instanceof LocalDate) {
            return value.toString();
        }
        if (value instanceof LocalDateTime dateTime) {
            return DATE_TIME.format(dateTime);
        }
        if (value instanceof Boolean flag) {
            return flag ? "1" : "0";
        }
        if (value instanceof String text) {
            if (text.indexOf(StreamLoadClient.COLUMN_SEPARATOR) >= 0 || text.indexOf(StreamLoadClient.ROW_DELIMITER) >= 0
                    || NULL.equals(text)) {
                // 不带内容
                throw new IllegalArgumentException("文本里有不能导入的字符（0x01、0x02），或者内容正好是空值的写法");
            }
            return text;
        }
        throw new IllegalArgumentException("不支持导入这种类型：" + value.getClass().getName());
    }

    private record Sealed(String label, byte[] data, int rows) {
    }
}
