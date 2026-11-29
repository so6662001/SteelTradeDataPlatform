package com.sdp.common.params;

import java.time.LocalDateTime;

/**
 * 一个参数此刻生效的取值。
 *
 * @param definition    参数的定义
 * @param value         取值（整理过的写法）
 * @param versionNo     版本号；用默认值时是 0
 * @param effectiveFrom 从什么时候起生效；用默认值时为 null
 * @param usingDefault  是不是默认值（这个参数还没有生效过任何变更）
 */
public record EffectiveParam(ParamDefinition definition, String value, int versionNo, LocalDateTime effectiveFrom,
        boolean usingDefault) {
}
