package com.sdp.masterdata.change;

import com.sdp.common.error.ErrorCode;

/**
 * 主数据变更流程的错误码，占用 x8xx 子段里后两位 01 至 19（登记在 backend/README.md 的“主数据变更流程”一节）。
 * 操作本身不合四个模块的规则时，原样抛出那个模块自己的错误码（36xx、37xx），不在这里另起。
 *
 * <p>提示会返回给调用方，不带内部细节。具体是哪一条没过，抛出时在提示后面补一句。
 */
public enum MasterChangeErrorCode implements ErrorCode {

    /** 变更单的内容本身不对：没有操作、操作的种类或字段写错、文字太长。 */
    CHANGE_INVALID(2801, 400, "变更单的内容不对"),
    /** 生效日期没给，或者早于今天。 */
    EFFECTIVE_DATE_INVALID(2802, 400, "生效日期不对"),

    CHANGE_NOT_FOUND(3801, 404, "变更单不存在"),
    /** SM-25 以外的转换。 */
    STATUS_INVALID(3802, 409, "变更单现在的状态不能这样操作"),
    /** 带条件的更新没有改到行：别人先处理了，或者草稿在评估以后又改过。 */
    STATE_CHANGED(3803, 409, "变更单已经被处理过或者改过，请刷新后再看"),
    /** 草稿只有起草人能改、能放弃、能提交；撤回只有提交人能做。 */
    NOT_SUBMITTER(3804, 409, "只有起草人可以做这个操作"),
    SELF_REVIEW(3805, 409, "提交人不能复核自己的变更"),
    /** MD-32、原型：大类变更以后有厂家会失去范围。 */
    SCOPE_LOSS(3806, 409, "有厂家会失去范围，不能提交"),
    /** 大类变更的生效日期不早于公示期结束。 */
    NOTICE_PERIOD(3807, 409, "生效日期没有留出公示期"),
    /** 大类变更提交前要确认已核对权限影响评估。 */
    IMPACT_NOT_ACKED(3808, 409, "要先确认已经核对权限影响评估"),
    /** 只有历史数据“可以申请重算”的变更才能勾选申请重算。 */
    RECALC_NOT_APPLICABLE(3809, 409, "这张变更不能申请重算历史数据"),
    BACKFILL_BATCH_NOT_FOUND(3810, 404, "回补批次不存在");

    private final int code;
    private final int httpStatus;
    private final String message;

    MasterChangeErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    @Override
    public int code() {
        return code;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }

    @Override
    public String message() {
        return message;
    }
}
