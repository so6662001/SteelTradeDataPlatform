package com.sdp.masterdata.dict.persistence.biz;

/**
 * 这个包里访问类用的小工具。
 */
final class DictTables {

    private DictTables() {
    }

    /** 表名只在测试时换成临时表；这里保证换进来的只能是一个普通的表名。 */
    static String checked(String table) {
        if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        return table;
    }

    /** n 个问号，用逗号隔开。 */
    static String marks(int count) {
        if (count < 1) {
            throw new IllegalArgumentException("至少要有一个值");
        }
        return "?, ".repeat(count - 1) + "?";
    }
}
