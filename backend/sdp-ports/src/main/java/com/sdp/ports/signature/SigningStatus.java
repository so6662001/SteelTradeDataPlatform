package com.sdp.ports.signature;

/**
 * 签署任务的状态。待签署可以变成其余四种之一，其余四种都是终态。
 */
public enum SigningStatus {

    /** 待签署 */
    PENDING,
    /** 已签署 */
    SIGNED,
    /** 已拒签 */
    REJECTED,
    /** 已过期 */
    EXPIRED,
    /** 已撤销 */
    CANCELLED
}
