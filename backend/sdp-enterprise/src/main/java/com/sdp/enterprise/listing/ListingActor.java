package com.sdp.enterprise.listing;

/** 谁触发的上架状态变化。枚举名会写进数据库，定了以后不要改。 */
public enum ListingActor {

    /** 下游企业自己（企业管理员）。 */
    ENTERPRISE,

    /** 平台运营。 */
    OPERATOR,

    /** 系统：企业退出板块时自动下架。 */
    SYSTEM
}
