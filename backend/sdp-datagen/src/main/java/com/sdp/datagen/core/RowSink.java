package com.sdp.datagen.core;

import java.util.List;

/**
 * 生成器把造好的行交到这里。后面怎么分批、限速、写到哪里，生成器不用管。
 */
public interface RowSink {

    /**
     * @param table 写哪张表
     * @param rows  要写的行，每行各列的值，顺序和 {@link TableSpec#columns()} 一样
     */
    void write(TableSpec table, List<Object[]> rows);
}
