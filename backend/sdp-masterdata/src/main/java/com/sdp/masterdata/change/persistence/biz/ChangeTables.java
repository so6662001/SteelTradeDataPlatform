package com.sdp.masterdata.change.persistence.biz;

/**
 * 这个包里几个访问类共用的小工具。
 */
final class ChangeTables {

    private ChangeTables() {
    }

    /** 表名只在测试时换成临时表；这里保证换进来的只能是一个普通的表名。 */
    static String checked(String table) {
        if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        return table;
    }

    static String limit(String text, int max) {
        if (text == null || text.length() <= max) {
            return text;
        }
        return text.substring(0, max - 1) + "…";
    }
}
