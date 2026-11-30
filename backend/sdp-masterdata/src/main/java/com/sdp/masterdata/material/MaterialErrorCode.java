package com.sdp.masterdata.material;

import com.sdp.common.error.ErrorCode;

/**
 * 材质牌号、生产厂家与品牌的错误码，占用 x7xx 子段里后两位 30 至 49（登记在 backend/README.md 的“材质、生产厂家与品牌”一节）。
 * 材质（{@code com.sdp.masterdata.material}）和生产厂家与品牌（{@code com.sdp.masterdata.mill}）两个包共用。
 *
 * <p>提示会返回给调用方，不带内部细节。具体是哪一条规则没过，抛出时在提示后面补一句。
 */
public enum MaterialErrorCode implements ErrorCode {

    /** 变更的内容本身不对：牌号、名称、别名的写法和长度，别名自己重复这些，和现有的数据无关。 */
    CHANGE_INVALID(2730, 400, "变更的内容不对"),

    GRADE_NOT_FOUND(3730, 404, "材质牌号不存在"),

    /** 标准牌号全平台不重复；也不能和已经登记的别名相同。 */
    GRADE_CONFLICT(3731, 409, "这个牌号已经登记过了"),

    /** 一个写法只能归到一个牌号。 */
    GRADE_ALIAS_CONFLICT(3732, 409, "这个别名已经登记在别的牌号下"),

    /** 带条件的更新没有改到行，或者唯一键拦下了：校验以后、生效之前，数据被别的变更改过。 */
    STATE_CHANGED(3733, 409, "数据已经被别的变更改过，请重新校验"),

    NO_CHANGE(3734, 409, "和现在的内容一样，没有需要生效的变化"),

    MILL_NOT_FOUND(3735, 404, "生产厂家不存在"),

    MILL_CONFLICT(3736, 409, "已经有同名的生产厂家"),

    BRAND_NOT_FOUND(3737, 404, "品牌不存在"),

    /** 同一个大类里品牌不能重名，别名也不能和别的品牌的名称、别名相同（MD-31：识别和别名匹配在大类内进行）。 */
    BRAND_WORD_CONFLICT(3738, 409, "同一个大类里已经有相同的品牌名称或别名"),

    /** 品牌适用的大类要是品类树里有的大类。 */
    BRAND_CATEGORY_INVALID(3739, 409, "品牌适用的大类不存在"),

    /** MD-31 第 5 点：“无品牌”是标准值，只能维护别名和适用的大类；不能停用、不能关联企业，也不能再建一个。 */
    NO_BRAND_PROTECTED(3740, 409, "标准值“无品牌”不能这样改"),

    /** MD-31 第 4 点、原型的编辑表单：只能关联到已经取得厂家资格的企业。 */
    BRAND_OWNER_NOT_QUALIFIED(3741, 409, "只能关联到已经取得厂家资格的企业"),

    /** 品牌停用以后不能再关联企业；要先启用。 */
    BRAND_DISABLED(3742, 409, "品牌已经停用");

    private final int code;
    private final int httpStatus;
    private final String message;

    MaterialErrorCode(int code, int httpStatus, String message) {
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
