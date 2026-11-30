package com.sdp.datagen.persistence.biz;

/**
 * 造数工具在业务库里用到的表的名字。正式运行用 {@link #DEFAULT}；表名可以换只是为了集成测试用临时表
 * （it_datagen_ 开头），不动正式的表。
 *
 * @param enterprise 企业板块档案
 * @param status     下游企业的板块状态
 * @param event      板块状态的变更事件
 * @param buyer      购买主体
 * @param member     集团归并关系
 * @param warehouse  标准仓库
 * @param alias      标准仓库的名称和别名
 * @param region     行政区划字典。造数工具只读它
 */
public record BizGenTables(String enterprise, String status, String event, String buyer, String member,
        String warehouse, String alias, String region) {

    public static final BizGenTables DEFAULT = new BizGenTables("enterprise", "enterprise_downstream_status",
            "enterprise_status_event", "buyer", "buyer_member", "md_warehouse", "md_warehouse_alias", "md_region");

    public BizGenTables {
        for (String table : new String[] {enterprise, status, event, buyer, member, warehouse, alias, region}) {
            if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("表名不合法");
            }
        }
    }

    /** 给要写的七张表的名字前面加一段，例如 it_datagen_x_。行政区划字典不加：它只读，读的就是正式的那张。 */
    public static BizGenTables withPrefix(String prefix) {
        return new BizGenTables(prefix + DEFAULT.enterprise, prefix + DEFAULT.status, prefix + DEFAULT.event,
                prefix + DEFAULT.buyer, prefix + DEFAULT.member, prefix + DEFAULT.warehouse, prefix + DEFAULT.alias,
                DEFAULT.region);
    }
}
