package com.sdp.enterprise.persistence.biz;

/**
 * 这个模块的五张表的名字。正式运行用 {@link #DEFAULT}；表名可以换只是为了集成测试用临时表（it_ent_ 开头），不动正式的表。
 *
 * @param enterprise  企业板块档案
 * @param status      下游企业的板块状态
 * @param event       板块状态的变更事件
 * @param buyer       购买主体
 * @param member      集团归并关系
 */
public record EnterpriseTables(String enterprise, String status, String event, String buyer, String member) {

    public static final EnterpriseTables DEFAULT = new EnterpriseTables("enterprise", "enterprise_downstream_status",
            "enterprise_status_event", "buyer", "buyer_member");

    public EnterpriseTables {
        for (String table : new String[] {enterprise, status, event, buyer, member}) {
            if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("表名不合法");
            }
        }
    }

    /** 给每张表的名字前面加一段，例如 it_ent_x_。 */
    public static EnterpriseTables withPrefix(String prefix) {
        return new EnterpriseTables(prefix + DEFAULT.enterprise, prefix + DEFAULT.status, prefix + DEFAULT.event,
                prefix + DEFAULT.buyer, prefix + DEFAULT.member);
    }
}
