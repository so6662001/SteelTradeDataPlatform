package com.sdp.common.params;

import java.time.LocalDateTime;

/**
 * 一个对象（一个参数或一份规则）的一个生效过的版本。
 *
 * @param paramType     变更类型编码
 * @param objectKey     对象键
 * @param versionNo     版本号，从 1 起
 * @param value         内容
 * @param effectiveFrom 实际生效的时刻
 * @param changeId      对应的变更标识
 */
public record EffectiveContent(String paramType, String objectKey, int versionNo, String value,
        LocalDateTime effectiveFrom, long changeId) {
}
