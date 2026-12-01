package com.sdp.access.setting;

import com.sdp.access.AccessEnv;
import java.time.LocalDateTime;

/**
 * 规格写法声明的一次变更（表 spec_writing_declaration 的一行）。只插入，不改。
 *
 * @param declarationId 这次变更的内部标识
 * @param productId     适用的品名（主数据的品名标识）
 * @param changeSeq     这家企业这个环境这个品名的第几次变更，从 1 起
 * @param fromWriting   变更前的声明；第一次变更是自动识别
 * @param toWriting     变更后的声明，从 effectiveAt 起生效
 * @param effectiveAt   生效时间（东八区），就是保存的时间（保存即生效，业务方 2026-12-01 确认）
 * @param changedByName 操作人当时的姓名；没有登记姓名时为 null
 */
public record SpecWritingDeclaration(long declarationId, long enterpriseId, AccessEnv env, long productId,
                                     int changeSeq, SpecWriting fromWriting, SpecWriting toWriting,
                                     LocalDateTime effectiveAt, long changedBy, String changedByName,
                                     LocalDateTime createdAt) {
}
