package com.sdp.enterprise.scope.persistence.biz;

/**
 * 可见范围变更的四张表的名字。正式运行用 {@link #DEFAULT}；表名可以换只是为了集成测试用临时表（it_scp_ 开头），
 * 不动正式的表。
 *
 * @param change     变更单
 * @param category   变更单涉及的资格大类
 * @param record     操作记录
 * @param outRequest 对范围外品类的请求（按天合计）
 */
public record ScopeTables(String change, String category, String record, String outRequest) {

    public static final ScopeTables DEFAULT = new ScopeTables(JdbcScopeChangeStore.DEFAULT_CHANGE,
            JdbcScopeChangeStore.DEFAULT_CATEGORY, JdbcScopeChangeStore.DEFAULT_RECORD,
            JdbcScopeOutRequestStore.DEFAULT_TABLE);

    public ScopeTables {
        for (String table : new String[] {change, category, record, outRequest}) {
            if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("表名不合法");
            }
        }
    }

    /** 给每张表的名字前面加一段，例如 it_scp_x_。 */
    public static ScopeTables withPrefix(String prefix) {
        return new ScopeTables(prefix + DEFAULT.change, prefix + DEFAULT.category, prefix + DEFAULT.record,
                prefix + DEFAULT.outRequest);
    }
}
