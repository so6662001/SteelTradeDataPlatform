package com.sdp.common.paging;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * 键集分页（翻页不用 OFFSET）：按若干列排序，下一页从“上一页最后一行之后”开始取。
 *
 * <p>依据 docs/dev/architecture.md 第 3.3 节：大表翻页用键集分页，不许用 OFFSET。
 *
 * <p>排序列要求：
 * <ul>
 * <li>合起来能唯一确定一行（一般是 业务日期 加 主键标识），不然翻页会丢行或重复；</li>
 * <li>企业标识不放在排序列里，它是固定的等值条件，由调用方自己写在 WHERE 里；</li>
 * <li>排序列接在企业标识后面要正好是主键或某个索引的前几列，这样每一页都是一次范围扫描；</li>
 * <li>所有排序列同一个方向（都升序或都降序），这样才能写成 (a, b) &gt; (?, ?) 让数据库直接定位。</li>
 * </ul>
 *
 * <p>用法（Mapper 和 JdbcTemplate 都一样，这个类只管生成片段和游标）：
 * <pre>
 * KeysetSpec spec = KeysetSpec.descending("biz_date", "id");
 * List&lt;Object&gt; args = new ArrayList&lt;&gt;(List.of(enterpriseId, from, to));
 * String sql = "SELECT id, biz_date, qty FROM detail_x WHERE enterprise_id = ? AND biz_date &gt;= ? AND biz_date &lt; ?";
 * if (cursor != null) {
 *     sql += " AND " + spec.predicate();
 *     args.addAll(KeysetCursor.decode(cursor, LocalDate.class, Long.class));
 * }
 * sql += " ORDER BY " + spec.orderBy() + " LIMIT " + spec.fetchSize(pageSize);
 * List&lt;Row&gt; rows = jdbc.query(sql, mapper, args.toArray());
 * KeysetPage&lt;Row&gt; page = spec.page(rows, pageSize, r -&gt; List.of(r.bizDate(), r.id()));
 * </pre>
 */
public final class KeysetSpec {

    /** 一页最多多少行。 */
    public static final int MAX_PAGE_SIZE = 1000;

    private static final Pattern COLUMN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)?");

    private final List<String> columns;
    private final boolean ascending;

    private KeysetSpec(boolean ascending, String... columns) {
        if (columns.length == 0) {
            throw new IllegalArgumentException("至少要有一个排序列");
        }
        for (String column : columns) {
            if (column == null || !COLUMN.matcher(column).matches()) {
                throw new IllegalArgumentException("排序列的名字只能由字母、数字、下划线组成：" + column);
            }
        }
        this.columns = List.of(columns);
        this.ascending = ascending;
    }

    public static KeysetSpec ascending(String... columns) {
        return new KeysetSpec(true, columns);
    }

    public static KeysetSpec descending(String... columns) {
        return new KeysetSpec(false, columns);
    }

    /** 有游标时加在 WHERE 里的条件，例如 (biz_date, id) &lt; (?, ?)。参数是游标解码出来的值。 */
    public String predicate() {
        String operator = ascending ? ">" : "<";
        if (columns.size() == 1) {
            return columns.get(0) + " " + operator + " ?";
        }
        return "(" + String.join(", ", columns) + ") " + operator + " ("
                + "?, ".repeat(columns.size() - 1) + "?)";
    }

    /** ORDER BY 后面的内容，例如 biz_date DESC, id DESC。 */
    public String orderBy() {
        String direction = ascending ? " ASC" : " DESC";
        List<String> parts = new ArrayList<>();
        for (String column : columns) {
            parts.add(column + direction);
        }
        return String.join(", ", parts);
    }

    /** LIMIT 的值：比一页多取一行，用来判断还有没有下一页。 */
    public int fetchSize(int pageSize) {
        requirePageSize(pageSize);
        return pageSize + 1;
    }

    /**
     * 把查出来的行（最多 pageSize 加 1 行）整理成一页。
     *
     * @param rows      查出来的行
     * @param pageSize  一页多少行
     * @param keyOfRow  取一行的各排序列的值，顺序和排序列一致
     */
    public <T> KeysetPage<T> page(List<T> rows, int pageSize, Function<T, List<?>> keyOfRow) {
        requirePageSize(pageSize);
        if (rows.size() <= pageSize) {
            return new KeysetPage<>(rows, null);
        }
        List<T> items = rows.subList(0, pageSize);
        List<?> key = keyOfRow.apply(items.get(pageSize - 1));
        if (key.size() != columns.size()) {
            throw new IllegalArgumentException("游标的值应当有 " + columns.size() + " 个，实际是 " + key.size() + " 个");
        }
        return new KeysetPage<>(items, KeysetCursor.encode(key));
    }

    private static void requirePageSize(int pageSize) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("一页的行数要在 1 到 " + MAX_PAGE_SIZE + " 之间");
        }
    }
}
