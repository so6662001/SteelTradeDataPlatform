package com.sdp.datagen.core;

/**
 * 一张表（或者一类还没有表的数据）在某一档规模下要造多少。
 *
 * @param target 库名加表名；表还没建的写这类数据的名字，例如“销售明细”
 * @param rows   多少；{@link #UNKNOWN} 表示 performance.md 第 1 节没给能算出它的假设，没有算
 * @param unit   单位：一般是“行”；上传报文按“批”算
 * @param basis  这个数是怎么来的：文档哪里写的，或者是造数工具自己的假设
 */
public record TablePlan(String target, long rows, String unit, String basis) {

    public static final long UNKNOWN = -1;
    public static final String ROWS = "行";
    public static final String BATCHES = "批";

    /** 已经有表的：这张表要造多少行。 */
    public static TablePlan of(TableSpec table, long rows, String basis) {
        return new TablePlan(table.qualifiedName(), rows, ROWS, basis);
    }

    /** 表还没建的：这类数据要造多少行。 */
    public static TablePlan rows(String target, long rows, String basis) {
        return new TablePlan(target, rows, ROWS, basis);
    }

    /** 上传报文要多少批。 */
    public static TablePlan batches(String target, long batches, String basis) {
        return new TablePlan(target, batches, BATCHES, basis);
    }

    public static TablePlan unknown(String target, String basis) {
        return new TablePlan(target, UNKNOWN, ROWS, basis);
    }

    public boolean known() {
        return rows >= 0;
    }

    /** 算出来了，而且单位是行。 */
    public boolean countsAsRows() {
        return known() && ROWS.equals(unit);
    }
}
