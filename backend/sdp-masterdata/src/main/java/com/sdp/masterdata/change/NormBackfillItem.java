package com.sdp.masterdata.change;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 一条待回补项。
 *
 * @param changeType          变更种类：SPEC_ADD、ALIAS_ADD、DN_ENTRY_ADD
 * @param productName         品名；不属于一个品名的写适用范围
 * @param changeText          规格写法或清单变更
 * @param targetSpec          去向的规格
 * @param handlerName         处理人（变更单的提交人）
 * @param dimLogId            变更生效后在统计维度变更日志里的标识；还没生效的为 null，批次执行时要跳过
 * @param carriedFromBatchId  上一批没有达到条件留到这一批的：原来的批次；不是的为 null
 * @param enterpriseCount     涉及的企业数，执行时统计，只给平台内部排查；没统计的为 null
 * @param rowCount            涉及的行数，执行时统计
 * @param doneNote            回补了哪些周期和地区
 * @param missNote            哪些没有达到条件
 */
public record NormBackfillItem(long itemId, long batchId, long changeId, String changeNo, int opIndex,
                               String changeType, long productId, String productName, String changeText,
                               String targetSpec, long handlerId, String handlerName, long reviewerId,
                               String reviewerName, LocalDateTime reviewedAt, LocalDate changeEffectiveDate,
                               Long dimLogId, Long carriedFromBatchId, Integer enterpriseCount, Long rowCount,
                               String doneNote, String missNote) {
}
