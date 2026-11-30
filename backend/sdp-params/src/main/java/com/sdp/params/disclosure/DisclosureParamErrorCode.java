package com.sdp.params.disclosure;

import com.sdp.common.error.ErrorCode;

/**
 * 披露参数与分品类披露粒度的错误码，占用各分段 x8xx 子段里后两位 20 至 39 的号
 * （登记在 backend/README.md 的“披露参数与分品类披露粒度”一节）。
 *
 * <p>提交、复核、撤回这些流程上的错误用参数中心的错误码（x530 至 x534），没有权限用公共的 1102，这里不重复定义。
 * 提示会返回给调用方，不带内部细节。具体是哪一项不对，抛出时换成更具体的一句。
 */
public enum DisclosureParamErrorCode implements ErrorCode {

    /** 内容不是约定的写法：不是 JSON、缺了某一项、多了不认识的项、取值不在选项里。 */
    GRANULARITY_INVALID(2820, 400, "披露粒度的内容不对"),
    /** 品名以下查询的整周期只有旬、月、季、年四档（PV-133）：不能配到日，不提供周。 */
    WHOLE_PERIOD_INVALID(2821, 400, "整周期只能是旬、月、季、年，不能配到日，也不提供周"),
    /** 品名以下层级可组合的地区、时间（整周期）不能比同一个大类品名一级的更细。 */
    SUB_PRODUCT_TOO_FINE(2822, 400, "品名以下可组合的地区和时间不能比品名一级的更细"),
    /** 查“某个时刻生效的是哪一版”时给的时刻晚于现在：待生效的变更可能被撤销，将来的说不准。 */
    TIME_IN_FUTURE(2823, 400, "只能查现在和以前的时刻"),

    CATEGORY_NOT_FOUND(3820, 404, "大类不存在"),
    /** 停用的大类不能调整披露粒度。 */
    CATEGORY_DISABLED(3821, 409, "大类已停用，不能调整披露粒度"),
    /** 规格层级要求的标准化深度超出了这个大类现在的标准化深度（PV-63）。 */
    SPEC_LEVEL_BEYOND_DEPTH(3822, 409, "规格层级不能超出这个大类的标准化深度"),
    /** 大类的最细地区、时间只能在全平台参数的基础上调粗。 */
    FINER_THAN_GLOBAL(3823, 409, "不能比全平台的最细地区、时间粒度更细"),

    /** 披露粒度读不到，或者读到的内容不认识。不用起步值顶替，也不用过期的缓存。 */
    GRANULARITY_UNAVAILABLE(5820, 503, "披露粒度暂时读不到，请稍后再试");

    private final int code;
    private final int httpStatus;
    private final String message;

    DisclosureParamErrorCode(int code, int httpStatus, String message) {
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
