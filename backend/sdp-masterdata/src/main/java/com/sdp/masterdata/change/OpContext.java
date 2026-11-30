package com.sdp.masterdata.change;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 做一组操作时带给各个模块的上下文：写进它们的变更日志和操作留痕。
 *
 * @param changeNo     变更单号
 * @param operatorId   提交人的用户标识
 * @param operatorName 提交人的姓名
 * @param reason       变更原因
 * @param impact       影响的摘要
 * @param reviewedAt   复核通过的时间；试做时还没有，为 null
 * @param effectiveDate 变更单的生效日期，分段字典的新版本从这一天起；还没提交、没有生效日期时试做用当天
 */
public record OpContext(String changeNo, long operatorId, String operatorName, String reason, String impact,
                        LocalDateTime reviewedAt, LocalDate effectiveDate) {
}
