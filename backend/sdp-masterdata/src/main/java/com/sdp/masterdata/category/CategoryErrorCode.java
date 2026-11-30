package com.sdp.masterdata.category;

import com.sdp.common.error.ErrorCode;

/**
 * 品类树、品名与计量的错误码，占用 x6xx 子段里后两位 20 至 39（登记在 backend/README.md 的“品类树、品名与计量”一节）。
 *
 * <p>提示会返回给调用方，不带内部细节。具体是哪一条规则没过，抛出时在提示后面补一句。
 */
public enum CategoryErrorCode implements ErrorCode {

    /** 变更的内容本身不对：编码或名称的写法、深度的范围、单位的写法、换算比例这些，和现有的数据无关。 */
    CHANGE_INVALID(2620, 400, "变更的内容不对"),

    CATEGORY_NOT_FOUND(3620, 404, "大类不存在"),

    /** 大类的编码、名称都不能和已有的大类重复。 */
    CATEGORY_CONFLICT(3621, 409, "已经有相同编码或相同名称的大类"),

    PRODUCT_NOT_FOUND(3622, 404, "品名不存在"),

    /** 标准品名在全平台不重名（PG-O07“新增标准品名”）。 */
    PRODUCT_NAME_CONFLICT(3623, 409, "已经有同名的标准品名"),

    /** 模板不存在，或者这个模板不能用于按数量计量的品名（前四个模板只用于吨位）。 */
    TEMPLATE_NOT_USABLE(3624, 409, "统计维度模板不能用"),

    /** MD-18、MD-22：钢材只能按吨位；计量类型建好以后不能改；按数量的品名要有标准数量单位，按吨位的不能有。 */
    MEASURE_RULE_VIOLATED(3625, 409, "计量类型或数量单位不符合规则"),

    /** MD-15：每个大类有且只有一个“其他品名”归口，它不能改名、停用、移动、提升深度、配规则。 */
    LONG_TAIL_PROTECTED(3626, 409, "“其他品名”归口不能这样改"),

    /** 标准化深度一次只能提升一级，不能降低。 */
    DEPTH_STEP_INVALID(3627, 409, "标准化深度一次只能提升一级，不能降低"),

    /** 第二维度只有型材模板的品名能配。 */
    DIM2_NOT_APPLICABLE(3628, 409, "只有型材模板的品名能配置第二维度"),

    /** 品名只能移到另一个启用的、计量类型相同的大类。 */
    PRODUCT_MOVE_NOT_ALLOWED(3629, 409, "品名只能移到另一个启用的、计量类型相同的大类"),

    CATEGORY_DISABLED(3630, 409, "大类已经停用，不能在里面新增品名"),

    /** 带条件的更新没有改到行：校验以后、生效之前，数据被别的变更改过。 */
    STATE_CHANGED(3631, 409, "数据已经被别的变更改过，请重新校验"),

    NO_CHANGE(3632, 409, "和现在的内容一样，没有需要生效的变化"),

    /** MD-13：同一个牌号重复、判定和处理方式对不上、牌号在材质字典里不存在。 */
    COMPAT_RULE_INVALID(3633, 409, "兼容性规则不对");

    private final int code;
    private final int httpStatus;
    private final String message;

    CategoryErrorCode(int code, int httpStatus, String message) {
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
