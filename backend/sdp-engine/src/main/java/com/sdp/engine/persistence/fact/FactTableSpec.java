package com.sdp.engine.persistence.fact;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 要导入的一张主键表：表名，主键列，其余的列。导入的每一行按“主键列在前、其余列在后”的顺序给值。
 *
 * <p>删除一行时只需要主键，但分析库要求这一行的每一列都有值、非空的列不能是空。
 * 所以非空的非主键列要用 {@link #deleteFiller} 给一个删除行用的占位值（比如 0），没给的列删除行里填空值。
 * 占位值不会进到表里。
 */
public final class FactTableSpec {

    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0,63}");

    private final String table;
    private final List<String> keyColumns;
    private final List<String> valueColumns;
    private final Map<String, Object> deleteFillers;

    private FactTableSpec(String table, List<String> keyColumns, List<String> valueColumns,
            Map<String, Object> deleteFillers) {
        requireName(table);
        if (keyColumns.isEmpty()) {
            throw new IllegalArgumentException("至少要有一个主键列");
        }
        keyColumns.forEach(FactTableSpec::requireName);
        valueColumns.forEach(FactTableSpec::requireName);
        this.table = table;
        this.keyColumns = List.copyOf(keyColumns);
        this.valueColumns = List.copyOf(valueColumns);
        this.deleteFillers = Map.copyOf(deleteFillers);
    }

    public static FactTableSpec primaryKeyTable(String table, List<String> keyColumns, List<String> valueColumns) {
        return new FactTableSpec(table, keyColumns, valueColumns, Map.of());
    }

    /** 给一个非空的非主键列指定删除行用的占位值。 */
    public FactTableSpec deleteFiller(String valueColumn, Object filler) {
        if (!valueColumns.contains(valueColumn)) {
            throw new IllegalArgumentException(valueColumn + " 不是这张表的非主键列");
        }
        if (filler == null) {
            throw new IllegalArgumentException("占位值不能是空");
        }
        Map<String, Object> fillers = new HashMap<>(deleteFillers);
        fillers.put(valueColumn, filler);
        return new FactTableSpec(table, keyColumns, valueColumns, fillers);
    }

    /** 删除行里这一列填什么；没指定的返回 null。 */
    Object deleteFillerOf(String valueColumn) {
        return deleteFillers.get(valueColumn);
    }

    public String table() {
        return table;
    }

    public List<String> keyColumns() {
        return keyColumns;
    }

    public List<String> valueColumns() {
        return valueColumns;
    }

    /** 全部列：主键列在前。 */
    public List<String> columns() {
        List<String> all = new ArrayList<>(keyColumns);
        all.addAll(valueColumns);
        return all;
    }

    static void requireName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("表名、列名只能由小写字母、数字、下划线组成：" + name);
        }
    }
}
