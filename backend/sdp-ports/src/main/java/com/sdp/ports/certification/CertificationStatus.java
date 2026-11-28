package com.sdp.ports.certification;

/**
 * 企业认证状态。只有 {@link #CERTIFIED} 算通过。
 */
public enum CertificationStatus {

    /** 已注册，还没有提交认证 */
    NOT_SUBMITTED,
    /** 已提交，货袋子审核中 */
    IN_REVIEW,
    /** 已认证 */
    CERTIFIED,
    /** 认证已失效（被驳回、被撤销或过期） */
    INVALIDATED
}
