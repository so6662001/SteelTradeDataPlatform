package com.sdp.params.disclosure;

import com.sdp.common.error.ErrorCode;

/**
 * 分品类披露粒度里 2026-12 新增的两条规则的错误码，占用 3xxx 分段 x9xx 子段里后两位 80 至 89 的号
 * （T-M4-24、T-M4-25；登记在 backend/README.md 的错误码表和“披露参数与分品类披露粒度”一节）。
 * 原有的规则还用 {@link DisclosureParamErrorCode}。提示会返回给调用方，不带内部细节。
 */
public enum DisclosureRuleErrorCode implements ErrorCode {

    /**
     * 品名以下层级可组合的地区只能是全国（需求文档 21.21，PV-61、PV-112）。提交的变更带省、地级市的一律拒绝；
     * 提交时拦一次，复核通过时再拦一次。
     */
    SUB_PRODUCT_REGION_NOT_NATIONAL(3980, 409, "品名以下的层级只出全国的数，可组合的地区只能选全国，不能配到省、地级市"),
    /**
     * 大类单独设的品名以下查询的整周期不得比全平台默认值更细（需求文档 21.23，PV-133）。
     * “更细”指周期更短：旬比月细、月比季细、季比年细。按提交、复核那一刻生效的默认值查。
     */
    WHOLE_PERIOD_FINER_THAN_DEFAULT(3981, 409, "单独设的整周期不能比全平台默认值更细");

    private final int code;
    private final int httpStatus;
    private final String message;

    DisclosureRuleErrorCode(int code, int httpStatus, String message) {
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
