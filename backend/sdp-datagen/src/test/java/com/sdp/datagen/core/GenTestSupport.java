package com.sdp.datagen.core;

import com.sdp.common.app.SdpDatabase;
import com.sdp.datagen.core.ReferenceData.City;
import com.sdp.datagen.scale.ScaleProfile;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 不连数据库的测试用的几样东西：固定的行政区划、把行收起来的 RowSink、放在内存里的 GenStore。
 */
public final class GenTestSupport {

    /** 测试里固定用的基准日期。 */
    public static final LocalDate AS_OF = LocalDate.of(2026, 11, 30);

    /** 八个虚构的地级行政区，里面有“市辖区”“县”这种光看名字不知道是哪里的。 */
    public static final List<City> CITIES = List.of(
            new City("110100", "110000", "市辖区", "甲市"),
            new City("320100", "320000", "乙东市", "乙省"),
            new City("320500", "320000", "乙南市", "乙省"),
            new City("330100", "330000", "丙州市", "丙省"),
            new City("440300", "440000", "丁海市", "丁省"),
            new City("500200", "500000", "县", "戊市"),
            new City("510100", "510000", "己都市", "己省"),
            new City("659000", "650000", "自治区直辖县级行政区划", "庚自治区"));

    private GenTestSupport() {
    }

    public static GenContext context(ScaleProfile profile, long seed) {
        return context(profile, seed, AS_OF);
    }

    public static GenContext context(ScaleProfile profile, long seed, LocalDate asOf) {
        return new GenContext(profile, seed, asOf, () -> CITIES);
    }

    /** 把一个生成器的全部单元造出来，每张表的行按单元的顺序收在一起。 */
    public static Map<TableSpec, List<Object[]>> generateAll(DomainGenerator generator, GenContext context) {
        Collected collected = new Collected();
        for (int unit = 0; unit < generator.units(context); unit++) {
            generator.generate(context, unit, collected);
        }
        generator.tables().forEach(table -> collected.rows.computeIfAbsent(table, key -> new ArrayList<>()));
        return collected.rows;
    }

    /** 一行里某一列的值。 */
    public static Object value(TableSpec table, Object[] row, String column) {
        int index = table.columns().indexOf(column);
        if (index < 0) {
            throw new IllegalArgumentException(table.name() + " 没有 " + column + " 这一列");
        }
        return row[index];
    }

    /** 把一批行变成文字，比较两次造出来的数据是不是一模一样用。 */
    public static List<String> text(List<Object[]> rows) {
        return rows.stream().map(Arrays::toString).toList();
    }

    /** 把行收起来的 RowSink。 */
    public static final class Collected implements RowSink {

        public final Map<TableSpec, List<Object[]>> rows = new LinkedHashMap<>();

        @Override
        public synchronized void write(TableSpec table, List<Object[]> batch) {
            rows.computeIfAbsent(table, key -> new ArrayList<>()).addAll(batch);
        }
    }

    /**
     * 放在内存里的 GenStore：按主键去重，已经有的行跳过，和数据库里“冲突时跳过”一样。
     * 记下每一批写了多少行、删表的先后。
     *
     * <p>主键默认是第一列。主键是前几列合起来的表（企业状态事件是企业标识加版本号），建的时候说明是前几列，
     * 不然同一家企业的几条事件会被当成一行。
     */
    public static final class MemoryStore implements GenStore {

        public final Map<TableSpec, Map<Object, Object[]>> tables = new LinkedHashMap<>();
        public final List<Integer> batchSizes = new ArrayList<>();
        public final List<String> deleteOrder = new ArrayList<>();
        private final Function<TableSpec, Integer> keyColumns;

        public MemoryStore() {
            this(table -> 1);
        }

        /** @param keyColumns 一张表的主键是前几列 */
        public MemoryStore(Function<TableSpec, Integer> keyColumns) {
            this.keyColumns = keyColumns;
        }

        @Override
        public synchronized void insert(TableSpec table, List<Object[]> rows) {
            batchSizes.add(rows.size());
            Map<Object, Object[]> stored = tables.computeIfAbsent(table, key -> new LinkedHashMap<>());
            int width = keyColumns.apply(table);
            rows.forEach(row -> stored.putIfAbsent(width == 1 ? row[0] : List.of(Arrays.copyOf(row, width)), row));
        }

        @Override
        public synchronized long countGenerated(TableSpec table) {
            return tables.getOrDefault(table, Map.of()).size();
        }

        @Override
        public synchronized int deleteGenerated(TableSpec table, int limit) {
            Map<Object, Object[]> stored = tables.computeIfAbsent(table, key -> new LinkedHashMap<>());
            if (!deleteOrder.contains(table.name())) {
                deleteOrder.add(table.name());
            }
            List<Object> keys = stored.keySet().stream().limit(limit).toList();
            keys.forEach(stored::remove);
            return keys.size();
        }

        public Function<SdpDatabase, GenStore> asStores() {
            return database -> this;
        }
    }
}
