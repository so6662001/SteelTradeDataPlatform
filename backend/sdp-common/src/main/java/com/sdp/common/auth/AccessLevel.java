package com.sdp.common.auth;

/**
 * 对一项功能的权限程度（PRD 01 第 3.4 节矩阵里的 ○ 和 ●）。
 */
public enum AccessLevel {

    /** ○ 只读 */
    READ,
    /** ● 可操作。可操作的自然也能看 */
    OPERATE;

    /** 有这个程度的权限，够不够做要求 required 程度的事。 */
    public boolean covers(AccessLevel required) {
        return this.ordinal() >= required.ordinal();
    }
}
