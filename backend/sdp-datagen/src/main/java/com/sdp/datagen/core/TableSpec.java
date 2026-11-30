package com.sdp.datagen.core;

import com.sdp.common.app.SdpDatabase;
import java.util.List;

/**
 * 生成器要写的一张表：在哪个库、叫什么、写哪几列。生成器交出来的每一行，值的顺序和这里的列一样。
 *
 * @param database 在哪个库。写它用的是这个库里本来就负责写这些表的那个应用的账号
 * @param name     正式的表名
 * @param columns  要写的列
 */
public record TableSpec(SdpDatabase database, String name, List<String> columns) {

    public TableSpec {
        columns = List.copyOf(columns);
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("至少要写一列");
        }
    }

    public static TableSpec of(SdpDatabase database, String name, String... columns) {
        return new TableSpec(database, name, List.of(columns));
    }

    /** 库名加表名，例如 sdp_biz.enterprise。 */
    public String qualifiedName() {
        return database.schema() + "." + name;
    }
}
