package com.sdp.masterdata.change;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 一个归一回补批次。
 *
 * @param effectiveDate 回补生效日
 * @param startedAt     开始执行的时间；没执行的为 null
 * @param finishedAt    执行结束的时间
 * @param note          执行结果的说明
 */
public record NormBackfillBatch(long batchId, LocalDate effectiveDate, NormBackfillBatchStatus status,
                                LocalDateTime startedAt, LocalDateTime finishedAt, String note,
                                LocalDateTime createdAt) {
}
