package com.sdp.params;

import com.sdp.common.params.PlatformParams;

/**
 * 两张“此刻生效的内容”表：平台参数一张，规则型变更一张。
 *
 * @param platform 平台参数（param_effective）
 * @param rules    规则型变更（param_rule_effective）
 */
public record EffectiveStores(ParamEffectiveStore platform, ParamEffectiveStore rules) {

    /** 这个变更类型的内容生效以后放在哪一张表里。 */
    public ParamEffectiveStore of(String paramType) {
        return PlatformParams.CHANGE_TYPE.equals(paramType) ? platform : rules;
    }
}
