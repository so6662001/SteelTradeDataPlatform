package com.sdp.enterprise.listing;

/** 一版画像的状态。枚举名会写进数据库，定了以后不要改。 */
public enum ProfileState {

    /** 随上架申请等待审核。 */
    PENDING,

    /** 现行。 */
    EFFECTIVE,

    /** 已被后一版取代。 */
    SUPERSEDED,

    /** 审核没有通过。 */
    REJECTED
}
