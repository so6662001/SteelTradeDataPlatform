package com.sdp.masterdata.dimension;

import com.sdp.common.error.ErrorCode;

/**
 * 统计维度、分段与取值表的错误码，占用 x7xx 子段里后两位 01 至 29（登记在 backend/README.md 的“统计维度、分段与取值表”一节）。
 * 品名不存在用品类树的 {@code CategoryErrorCode.PRODUCT_NOT_FOUND}（3622），不另起一个。
 *
 * <p>提示会返回给调用方，不带内部细节。具体是哪一条规则没过，抛出时在提示后面补一句。
 */
public enum DimensionErrorCode implements ErrorCode {

    /** 变更的内容本身不对：写法、数的范围这些，和现有的数据无关。 */
    CHANGE_INVALID(2701, 400, "变更的内容不对"),

    /** 这个品名的模板里没有这个维度。 */
    DIM_NOT_FOUND(3701, 404, "这个品名没有这个统计维度"),
    VALUE_NOT_FOUND(3702, 404, "标准规格或标准取值不存在"),
    /** 同一个品名同一个维度里，统一写法以后相同的只能有一个。 */
    VALUE_CONFLICT(3703, 409, "已经有相同写法的标准规格或标准取值"),
    /** 型材的第二维度、材质、生产厂家与品牌这些维度的取值不在标准规格清单和标准取值表里。 */
    VALUE_SOURCE_NOT_LISTED(3704, 409, "这个维度的取值不在标准规格清单或标准取值表里维护"),
    /** 候选的不能启停，只能入表或忽略；已启用、停用的不能当候选忽略。 */
    VALUE_STATUS_INVALID(3705, 409, "取值现在的状态不能这样改"),
    /** 需求 10.7：已在合并组里的规格，停用前先调整合并组。 */
    VALUE_IN_MERGE_GROUP(3706, 409, "规格在合并组里，先调整合并组"),
    /** 一种写法只能对到一个标准取值，也不能和某个标准写法相同。 */
    ALIAS_CONFLICT(3707, 409, "这种写法已经登记过，或者和一个标准写法相同"),
    ALIAS_NOT_FOUND(3708, 404, "别名不存在"),
    DN_NOT_FOUND(3709, 404, "对照表里没有这个公称口径"),
    /** 一个外径、一种叫法只能对到一个公称口径。 */
    DN_ENTRY_CONFLICT(3710, 409, "这个外径或叫法已经在对照表里"),
    /** MD-38：标准外径不能改。 */
    DN_STD_OD_FIXED(3711, 409, "标准外径不能改，也不能去掉"),
    /** MD-38：不同公称口径的外径范围（外径加减容差）不能重叠。 */
    DN_OD_OVERLAP(3712, 409, "外径在容差内和别的公称口径冲突"),
    DN_ENTRY_NOT_FOUND(3713, 404, "对照表里没有这一行"),
    /** MD-37：至少两个规格；一个规格只能属于一个组；成员要是这个品名族的标准规格。 */
    MERGE_GROUP_INVALID(3714, 409, "规格合并组不符合规则"),
    MERGE_GROUP_NOT_FOUND(3715, 404, "规格合并组不存在"),
    /** 管材、板材不分段；型材的第二维度按品名配置的那一种分段。 */
    BAND_NOT_APPLICABLE(3716, 409, "这个维度不能这样分段"),
    /** PV-79：互不重叠、覆盖全部、左闭右开、首末段开口。 */
    BAND_INVALID(3717, 409, "分段不符合规则"),
    THEORY_WEIGHT_NOT_APPLICABLE(3718, 409, "只有型材模板的品名有理论重量表"),
    /** 带条件的更新没有改到行：校验以后、生效之前，数据被别的变更改过。 */
    STATE_CHANGED(3719, 409, "数据已经被别的变更改过，请重新校验"),
    NO_CHANGE(3720, 409, "和现在的内容一样，没有需要生效的变化");

    private final int code;
    private final int httpStatus;
    private final String message;

    DimensionErrorCode(int code, int httpStatus, String message) {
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
