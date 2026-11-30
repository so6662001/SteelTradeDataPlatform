package com.sdp.enterprise.admission;

/**
 * 一份申请现在不能通过的原因。四样都没有才能通过（AUTH-14）。
 */
public enum ApproveBlocker {

    /** 申报的经营大类都不在受理范围内。 */
    NO_ACCEPTED_CATEGORY(AdmissionErrorCode.ADMISSION_NO_ACCEPTED_CATEGORY),

    /** 企业类型本版没有纳入。 */
    FORM_NOT_ADMITTED(AdmissionErrorCode.ADMISSION_FORM_NOT_ADMITTED),

    /** 企业认证没有通过。真的通过时由板块状态的准入入口再核一遍，没通过报端口的 3281。 */
    NOT_CERTIFIED(null),

    /** 没有确认现行的《数据授权协议》。 */
    AGREEMENT_NOT_CONFIRMED(AdmissionErrorCode.ADMISSION_AGREEMENT_NOT_CONFIRMED);

    private final AdmissionErrorCode errorCode;

    ApproveBlocker(AdmissionErrorCode errorCode) {
        this.errorCode = errorCode;
    }

    /** 因为它不能通过时报哪个错误码；企业认证没通过用端口的错误码，这里是 null。 */
    public AdmissionErrorCode errorCode() {
        return errorCode;
    }
}
