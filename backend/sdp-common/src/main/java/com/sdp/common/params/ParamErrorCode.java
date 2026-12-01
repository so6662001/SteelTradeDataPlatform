package com.sdp.common.params;

import com.sdp.common.error.ErrorCode;

/**
 * 参数中心与双人复核的错误码，占用各分段 x5xx 子段里后两位 30 至 59 的号
 * （登记在 backend/README.md 的“参数中心与双人复核”一节）。
 *
 * <p>变更不存在用公共的 3101，状态不允许这个操作用公共的 3102，没有权限用公共的 1102，这里不重复定义。
 * 提示会返回给调用方，不带内部细节。
 */
public enum ParamErrorCode implements ErrorCode {

    /** 提交人不能复核（通过或驳回）自己提交的变更。按用户标识判断，换一个角色也一样。 */
    SELF_REVIEW_FORBIDDEN(1530, 403, "提交人不能复核自己提交的变更"),

    /** 取值不合类型、不在取值范围或选项里，或者规则的内容没有通过那一类规则自己的检查。 */
    VALUE_INVALID(2530, 400, "取值不合要求"),
    /** 生效方式和生效时间对不上，或者生效时间不晚于现在、早于提前公告期满的时刻。 */
    EFFECTIVE_TIME_INVALID(2531, 400, "生效时间不合要求"),
    /** 这条变更必须提前公告，填的公告天数不够。 */
    ANNOUNCE_DAYS_INSUFFICIENT(2532, 400, "提前公告的天数不够"),

    /** 没有这个变更类型，或者这个类型里没有这个对象。 */
    UNKNOWN_OBJECT(3530, 404, "没有这个参数或变更类型"),
    /** 这个对象已经有一条待复核或待生效的变更。 */
    CHANGE_IN_FLIGHT(3531, 409, "这个对象已有一条在途的变更，请先处理完再提交新的"),
    /** 新的内容和现行的内容一样。 */
    VALUE_UNCHANGED(3532, 409, "新的内容和现行的内容相同"),
    /** 和相关参数的现行取值或在途变更冲突，例如价格的最小企业数不能低于 k。 */
    CONSTRAINT_CONFLICT(3533, 409, "和相关参数的取值冲突"),
    /** 复核时生效时间已经过了，或者离生效时间已经不够提前公告的天数。只能驳回或撤回后重新提交。 */
    EFFECTIVE_TIME_TOO_CLOSE(3534, 409, "生效时间已过或者不够提前公告的天数，请驳回后重新提交"),

    /**
     * “两项一起改”（一张变更单同时调大格子阈值 k 和最小回补批量）只用于收紧：k 的新值没有比现行的大，
     * 或者最小回补批量的新值比现行的小。调小仍走各自的单项变更和原来的规则。
     */
    PAIR_NOT_TIGHTENING(3535, 409, "两项一起改只用于收紧：格子阈值要调大，最小回补批量不能调小"),

    /** 参数读不到，或者读到的内容不认识。不用默认值顶替，也不用过期的缓存。 */
    PARAMS_UNAVAILABLE(5530, 503, "参数暂时读不到，请稍后再试");

    private final int code;
    private final int httpStatus;
    private final String message;

    ParamErrorCode(int code, int httpStatus, String message) {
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
