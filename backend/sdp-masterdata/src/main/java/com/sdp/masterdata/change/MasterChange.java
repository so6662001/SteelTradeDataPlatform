package com.sdp.masterdata.change;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 一张主数据变更单（业务库 master_change 的一行）。
 *
 * @param changeNo         变更单号，给人看的
 * @param objectType       变更的对象类型：第一个操作的对象类型
 * @param categoryCode     所属大类的编码；不属于某一个大类的为 null
 * @param target           变更的对象，给人看的写法
 * @param content          变更内容的摘要
 * @param ops              操作清单（JSON）；列表里不取，为 null
 * @param permissionChange 是不是大类变更（按权限变更管理）
 * @param revision         内容的修订号：草稿每改一次、每退回草稿一次加一
 * @param impact           影响评估（JSON）；没评估过、或者在列表里为 null
 * @param reason           变更原因；提交以前为 null
 * @param effectiveDate    生效日期；提交以前为 null
 * @param recalcRequested  是否申请按新方案重算历史数据
 * @param impactAcked      提交人是否确认已核对权限影响评估
 * @param noticeDays       提交时的公示期天数；不是大类变更的为 null
 * @param submitterId      起草人，也是提交人
 * @param noticePending    还没发出去的通知，两项相加：1 复核通过后的，2 生效后的
 * @param applyAttempts    到期生效试过几次没成
 * @param applyError       最近一次没成的原因
 */
public record MasterChange(long changeId, String changeNo, MasterChangeObject objectType, String categoryCode,
                           String target, String content, String ops, int opCount, boolean permissionChange,
                           MasterChangeStatus status, int revision, String impact, LocalDateTime assessedAt,
                           String reason, LocalDate effectiveDate, boolean recalcRequested, boolean impactAcked,
                           Integer noticeDays, long submitterId, String submitterName, LocalDateTime submittedAt,
                           Long reviewerId, String reviewerName, LocalDateTime reviewedAt, String reviewComment,
                           LocalDateTime withdrawnAt, LocalDateTime activatedAt, int noticePending,
                           int applyAttempts, String applyError, LocalDateTime nextAttemptAt,
                           LocalDateTime createdAt, LocalDateTime updatedAt) {

    public static final int NOTICE_REVIEWED = 1;
    public static final int NOTICE_EFFECTIVE = 2;
}
