package com.sdp.enterprise.ops.persistence.biz;

/**
 * 运营侧用到的两张表的名字。正式运行用 {@link #DEFAULT}；表名可以换只是为了集成测试用临时表（it_entops_ 开头）。
 *
 * @param quota 下游企业的限流配额（本任务建的）
 * @param event 板块状态的变更事件（T-M1-07 建的，这里只读它来列状态变更记录）
 */
public record EnterpriseOpsTables(String quota, String event) {

    public static final EnterpriseOpsTables DEFAULT = new EnterpriseOpsTables(JdbcIngestQuotaStore.DEFAULT_QUOTA,
            JdbcStatusChangeStore.DEFAULT_EVENT);

    public EnterpriseOpsTables {
        for (String table : new String[] {quota, event}) {
            if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("表名不合法");
            }
        }
    }

    /** 给每张表的名字前面加一段，例如 it_entops_x_。 */
    public static EnterpriseOpsTables withPrefix(String prefix) {
        return new EnterpriseOpsTables(prefix + DEFAULT.quota, prefix + DEFAULT.event);
    }
}
