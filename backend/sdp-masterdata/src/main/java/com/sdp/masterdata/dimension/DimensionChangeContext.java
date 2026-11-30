package com.sdp.masterdata.dimension;

import java.time.LocalDateTime;

/**
 * 一次变更是凭什么生效的。由调用 {@link DimensionChangeService#apply} 的一方（主数据变更流程，T-M1-05）给出。
 *
 * <p>变更到生效日期才生效，那时多半是定时任务在跑，所以“谁提交的”“什么时候复核通过的”要明确带进来；
 * 审计里的操作主体仍然按当时是谁在执行。
 *
 * @param changeRef    变更单号，记进变更日志和审计的“关联单号”
 * @param operatorId   提交这次变更的人的用户标识
 * @param operatorName 提交这次变更的人的姓名
 * @param reason       变更原因（处理依据），记进审计
 * @param impact       影响评估的结论，给人看的一句话，记进变更日志；可以为 null
 * @param reviewedAt   复核通过的时间，记进变更日志（V0.13：归一规则的每次变更要有复核时间）；还没有接上复核流程时可以为 null
 */
public record DimensionChangeContext(String changeRef, long operatorId, String operatorName, String reason,
                                     String impact, LocalDateTime reviewedAt) {

    public DimensionChangeContext {
        if (changeRef == null || changeRef.isBlank()) {
            throw new IllegalArgumentException("统计维度与取值表的变更要带变更单号");
        }
        if (operatorName == null || operatorName.isBlank()) {
            throw new IllegalArgumentException("统计维度与取值表的变更要带提交人的姓名");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("统计维度与取值表的变更要带变更原因");
        }
    }
}
