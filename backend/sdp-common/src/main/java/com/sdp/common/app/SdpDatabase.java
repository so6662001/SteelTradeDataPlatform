package com.sdp.common.app;

/**
 * 五个库。访问某个库的代码放在名字以 persistence.加库名 结尾（或中间带这一段）的包里。
 *
 * <p>依据 docs/dev/architecture.md 第 3.1 节。前四个在交易库（TiDB），事实库在分析库（StarRocks）。
 */
public enum SdpDatabase {
    /** 业务库 sdp_biz（交易库） */
    BIZ("sdp_biz", "业务库", true),
    /** 审计库 sdp_audit（交易库） */
    AUDIT("sdp_audit", "审计库", true),
    /** 明细库 sdp_detail（交易库） */
    DETAIL("sdp_detail", "明细库", true),
    /** 数据池结果库 sdp_pool（交易库） */
    POOL("sdp_pool", "数据池结果库", true),
    /** 事实库 sdp_fact（分析库） */
    FACT("sdp_fact", "事实库", false);

    private final String schema;
    private final String displayName;
    private final boolean transactional;

    SdpDatabase(String schema, String displayName, boolean transactional) {
        this.schema = schema;
        this.displayName = displayName;
        this.transactional = transactional;
    }

    /** 包名和配置项里代表这个库的一段，例如 detail。 */
    public String segment() {
        return name().toLowerCase();
    }

    /** 匹配访问这个库的包，例如 ..persistence.detail.. */
    public String packagePattern() {
        return "..persistence." + segment() + "..";
    }

    /** 数据库里的库名，例如 sdp_detail。 */
    public String schema() {
        return schema;
    }

    /** 中文名，用在提示里。 */
    public String displayName() {
        return displayName;
    }

    /** 是不是在交易库（TiDB）里。事实库在分析库（StarRocks）里。 */
    public boolean inTransactionalDatabase() {
        return transactional;
    }

    /** 按包名和配置项里的那一段找，找不到返回 null。 */
    public static SdpDatabase fromSegment(String segment) {
        for (SdpDatabase database : values()) {
            if (database.segment().equals(segment)) {
                return database;
            }
        }
        return null;
    }
}
