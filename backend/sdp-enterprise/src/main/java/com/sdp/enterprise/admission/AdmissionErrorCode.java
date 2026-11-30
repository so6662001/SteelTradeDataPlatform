package com.sdp.enterprise.admission;

import com.sdp.common.error.ErrorCode;

/**
 * 下游准入与入驻的错误码，占用 x6xx 子段里后两位 40 到 59 的号（登记在 backend/README.md 的“下游准入与入驻”一节）。
 *
 * <p>提示会返回给调用方，不带企业名称和内部细节。企业没有通过企业认证用端口的 3281，认证服务没有接入用企业模块的 5660，
 * 这里不重复定义。
 */
public enum AdmissionErrorCode implements ErrorCode {

    ADMISSION_NOT_FOUND(3640, 404, "准入申请不存在"),

    /** SM-03 里从现在的状态出发没有这条转换。 */
    ADMISSION_TRANSITION_NOT_ALLOWED(3641, 409, "准入申请当前的状态不允许这个操作"),

    /** 读到申请以后、更新之前，申请被别的操作改了。 */
    ADMISSION_STATUS_CONFLICT(3642, 409, "准入申请刚刚被别的操作改过，请刷新后再试"),

    /** 申报的大类品类里没有，或者已经停用。 */
    ADMISSION_CATEGORY_INVALID(3643, 400, "申报的经营大类不存在或已停用"),

    /** 主营大类没有标，或者标了不止一个（DN-129）。 */
    ADMISSION_MAIN_CATEGORY_INVALID(3644, 400, "须从申报的经营大类里标出一个主营大类"),

    /** 通过的条件之一：至少一个申报的大类在受理范围内（AUTH-14）。 */
    ADMISSION_NO_ACCEPTED_CATEGORY(3645, 409, "申报的经营大类都不在受理范围内，不能通过"),

    /** 企业类型没有纳入（本版只纳入贸易、经销企业）：不能通过，暂缓的也不能放回待审核。 */
    ADMISSION_FORM_NOT_ADMITTED(3646, 409, "这类企业本版没有纳入接入范围"),

    /** 通过的条件之一：已经确认现行的《数据授权协议》。 */
    ADMISSION_AGREEMENT_NOT_CONFIRMED(3647, 409, "企业还没有确认现行的数据授权协议，不能通过"),

    /** 登记意向只用于申报的大类全部不在受理范围内的申请。 */
    ADMISSION_INTENT_NOT_APPLICABLE(3648, 409, "申报的经营大类里有在受理范围内的，不能登记意向"),

    /** 暂缓只用于企业类型没有纳入、而且不是“全部不在受理范围内”的申请。 */
    ADMISSION_DEFER_NOT_APPLICABLE(3649, 409, "这份申请不符合暂缓的条件"),

    /** 登记意向的企业要等申报的大类开始受理以后才能重新提交、才能被通知“可以接入”。 */
    ADMISSION_SCOPE_NOT_OPENED(3650, 409, "申报的经营大类还都不在受理范围内"),

    ADMISSION_SUPPLEMENT_REQUIRED(3651, 400, "退回补充须列出需要补充的内容"),

    ADMISSION_REASON_REQUIRED(3652, 400, "须写明依据"),

    /** 这种协议一个已经生效的版本都没有。 */
    AGREEMENT_NOT_PUBLISHED(3653, 409, "协议还没有发布，暂时不能确认"),

    /** 确认时带的版本号不是现行版本。 */
    AGREEMENT_VERSION_OUTDATED(3654, 409, "协议已经更新，请阅读最新版本后再确认"),

    /** 确认必须是人主动勾选的。 */
    AGREEMENT_NOT_ACKNOWLEDGED(3655, 400, "须阅读并勾选同意后才能确认"),

    /** 认证、协议、确认带动关系以外的步骤，准入通过以后才能办。 */
    ONBOARDING_STEP_NOT_AVAILABLE(3656, 409, "准入通过以后才能办理这一步"),

    /** 规模档分钢材、非钢材两项，各自只在申报了那一类大类时能填（DN-130）。 */
    ADMISSION_SCALE_TIER_MISMATCH(3659, 400, "规模档和申报的经营大类对不上");

    private final int code;
    private final int httpStatus;
    private final String message;

    AdmissionErrorCode(int code, int httpStatus, String message) {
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
