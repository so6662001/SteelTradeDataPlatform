package com.sdp.enterprise.scope;

import com.sdp.common.error.ErrorCode;

/**
 * 可见范围变更的错误码，占用 x9xx 子段里后两位 10 到 29 的号（登记在 backend/README.md 的“可见范围变更”一节）。
 *
 * <p>提示会返回给调用方，不带企业名称和内部细节。增加资格大类时申报内容不对（大类、品名、材料、承诺）用厂家资格认证的
 * 3755 到 3760，这里不重复定义。
 */
public enum ScopeChangeErrorCode implements ErrorCode {

    SCOPE_CHANGE_NOT_FOUND(3910, 404, "范围变更单不存在"),
    /** SM-02 里从现在的状态出发没有这条转换。 */
    SCOPE_CHANGE_TRANSITION_NOT_ALLOWED(3911, 409, "范围变更单当前的状态不允许这个操作"),
    /** 读到以后、更新之前，变更单被别的操作改了。 */
    SCOPE_CHANGE_STATUS_CONFLICT(3912, 409, "范围变更单刚刚被别的操作改过，请刷新后再试"),
    /** 要减少的大类没有选、重复，或者不是这家企业自己现在有效的资格大类。 */
    SCOPE_CHANGE_CATEGORY_NOT_ACTIVE(3913, 400, "只能减少本企业现在有效的资格品类"),
    /** 减少以后一个有效的资格大类都不剩。全部移出走撤销资格。 */
    SCOPE_CHANGE_REMOVES_ALL(3914, 409, "不能移出全部资格品类；要全部移出请走撤销资格"),
    /** 减少之前没有确认受影响的内容（UP-117、OP-26）。 */
    SCOPE_CHANGE_IMPACT_NOT_CONFIRMED(3915, 400, "须先确认已经核对受影响的内容"),
    /** 同一家企业的同一个大类已经有一张还没有办完的变更单。 */
    SCOPE_CHANGE_ALREADY_OPEN(3916, 409, "这个资格品类已经有一张还没有办完的范围变更单"),
    /** 要增加的大类已经登记在这家企业的资格里。 */
    SCOPE_CHANGE_CATEGORY_REGISTERED(3917, 400, "要增加的资格品类已经登记着，不用再申请"),
    /** 这家企业没有厂家资格。 */
    SCOPE_CHANGE_QUALIFICATION_NOT_FOUND(3918, 404, "这家企业没有厂家资格"),
    /** 撤回只能由发起的一方做：厂家发起的由这家企业的企业管理员，运营发起的由发起的那个人。 */
    SCOPE_CHANGE_NOT_INITIATOR(3919, 409, "只有发起的一方可以撤回"),
    /** 生效日期早于今天，或者复核通过时还没有定。 */
    SCOPE_CHANGE_EFFECTIVE_DATE_INVALID(3920, 400, "生效日期须填写，并且不早于今天"),
    /** 复核人不能是发起人（OP-26）。 */
    SCOPE_CHANGE_REVIEWER_SAME(3921, 409, "复核须由发起人以外的另一人来做"),
    SCOPE_CHANGE_REJECT_REASON_REQUIRED(3922, 400, "驳回须写明原因"),
    /** 厂家资格不是已通过，或者已经过了有效期：这时不能增减资格大类。 */
    SCOPE_CHANGE_QUALIFICATION_NOT_EFFECTIVE(3923, 409, "厂家资格现在不是有效的，不能变更资格品类"),
    /** 运营发起时没有写原因。 */
    SCOPE_CHANGE_REASON_REQUIRED(3924, 400, "须写明原因");

    private final int code;
    private final int httpStatus;
    private final String message;

    ScopeChangeErrorCode(int code, int httpStatus, String message) {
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
