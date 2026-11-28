package com.sdp.testsupport.arch;

/**
 * 五个库。访问某个库的代码放在名字以 persistence.加库名 结尾（或中间带这一段）的包里。
 */
public enum SdpDatabase {
    /** 业务库 sdp_biz（交易库） */
    BIZ,
    /** 审计库 sdp_audit（交易库） */
    AUDIT,
    /** 明细库 sdp_detail（交易库） */
    DETAIL,
    /** 数据池结果库 sdp_pool（交易库） */
    POOL,
    /** 事实库 sdp_fact（分析库） */
    FACT;

    /** 包名里代表这个库的一段，例如 detail。 */
    public String segment() {
        return name().toLowerCase();
    }

    /** 匹配访问这个库的包，例如 ..persistence.detail.. */
    public String packagePattern() {
        return "..persistence." + segment() + "..";
    }
}
