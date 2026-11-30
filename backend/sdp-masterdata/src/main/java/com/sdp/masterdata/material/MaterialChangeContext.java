package com.sdp.masterdata.material;

/**
 * 一次材质牌号、生产厂家或品牌的变更是凭什么生效的。由调用“生效”入口的一方（主数据变更流程，T-M1-05）给出。
 *
 * <p>变更到生效日期才生效，那时多半是定时任务在跑，没有登录的人，所以“谁提交的”要明确带进来，
 * 记在变更日志和各表的“最后一次变更的人”上；审计里的操作主体仍然按当时是谁在执行（登录的人或系统任务）。
 *
 * @param changeRef    变更单号，记进变更日志和审计的“关联单号”
 * @param operatorId   提交这次变更的人的用户标识
 * @param operatorName 提交这次变更的人的姓名
 * @param reason       变更原因，记进审计
 * @param impact       影响评估的结论，给人看的一句话，记进变更日志；可以为 null
 */
public record MaterialChangeContext(String changeRef, long operatorId, String operatorName, String reason,
                                    String impact) {

    public MaterialChangeContext {
        if (changeRef == null || changeRef.isBlank()) {
            throw new IllegalArgumentException("主数据的变更要带变更单号");
        }
        if (operatorName == null || operatorName.isBlank()) {
            throw new IllegalArgumentException("主数据的变更要带提交人的姓名");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("主数据的变更要带变更原因");
        }
    }
}
