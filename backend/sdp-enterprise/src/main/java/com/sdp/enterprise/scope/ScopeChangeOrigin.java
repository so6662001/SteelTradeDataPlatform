package com.sdp.enterprise.scope;

/**
 * 变更单是谁发起的。发起人撤回、复核人不是发起人这两条规则都看它。
 */
public enum ScopeChangeOrigin {

    /** 厂家的企业管理员在上游厂家端发起。 */
    MILL,
    /** 平台运营在平台运营后台发起。 */
    OPERATOR
}
