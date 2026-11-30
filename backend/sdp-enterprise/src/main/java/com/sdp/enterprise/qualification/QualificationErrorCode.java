package com.sdp.enterprise.qualification;

import com.sdp.common.error.ErrorCode;

/**
 * 厂家资格认证的错误码，占用 x7xx 子段里后两位 50 到 69 的号（登记在 backend/README.md 的“厂家资格认证”一节）。
 *
 * <p>提示会返回给调用方，不带企业名称和内部细节。企业没有通过企业认证用端口的 3281，认证服务没有接入用企业模块的 5660，
 * 这里不重复定义。
 */
public enum QualificationErrorCode implements ErrorCode {

    /** 上游厂家端的接口：登录的企业没有有效的厂家资格（SM-01：只能用资格认证和演示看板）。 */
    QUALIFICATION_REQUIRED(3750, 403, "还没有取得有效的厂家资格，现在只能使用资格认证和演示看板"),
    QUALIFICATION_NOT_FOUND(3751, 404, "厂家资格不存在"),
    QUALIFICATION_APPLICATION_NOT_FOUND(3752, 404, "资格申请不存在"),
    /** SM-01 里从现在的状态出发没有这条转换。 */
    QUALIFICATION_TRANSITION_NOT_ALLOWED(3753, 409, "厂家资格当前的状态不允许这个操作"),
    /** 读到以后、更新之前，资格或者申请被别的操作改了。 */
    QUALIFICATION_STATUS_CONFLICT(3754, 409, "厂家资格刚刚被别的操作改过，请刷新后再试"),
    /** 没有申报资格大类，或者申报的大类品类里没有、已经停用、重复。 */
    QUALIFICATION_CATEGORY_INVALID(3755, 400, "须至少申报一个资格品类，且申报的品类要存在并且在用"),
    /** 某个大类没有选自产品名，或者选的品名不属于这个大类、已经停用。 */
    QUALIFICATION_PRODUCT_INVALID(3756, 400, "每个资格品类须选出自产的品名，且品名要属于这个品类并且在用"),
    /** 按材料清单，必传的没有传、同组任选其一的一份都没有、某个大类没有自产证明。 */
    QUALIFICATION_MATERIAL_MISSING(3757, 400, "证明材料不齐：每个资格品类都要有证明材料"),
    /** 材料不是本企业上传的、对应的清单项不存在或已停用、分大类的项没有指明大类或者指到了没有申报的大类。 */
    QUALIFICATION_MATERIAL_INVALID(3758, 400, "证明材料和材料清单对不上"),
    /** 品牌没有填、重复，适用的大类不在申报的资格品类里。 */
    QUALIFICATION_BRAND_INVALID(3759, 400, "须至少申报一个自有品牌，品牌适用的大类要在申报的资格品类里"),
    /** 提交必须勾选承诺。 */
    QUALIFICATION_COMMITMENT_REQUIRED(3760, 400, "须勾选承诺后才能提交"),
    QUALIFICATION_BASIS_REQUIRED(3761, 400, "须写明依据"),
    /** 初审通过的条件没有满足：逐个大类给结论、核实的自产品名、材料逐项相符、四项审核内容等。 */
    QUALIFICATION_REVIEW_INCOMPLETE(3762, 409, "初审通过的条件还没有满足"),
    /** 复核人不能是初审人（OP-25）。 */
    QUALIFICATION_SECOND_REVIEWER_SAME(3763, 409, "复核须由初审人以外的另一人来做"),
    /** 要关联的品牌已经登记在别的厂家名下。 */
    QUALIFICATION_BRAND_CONFLICT(3764, 409, "有品牌已经关联到别的厂家，不能重复关联"),
    QUALIFICATION_VALID_TO_INVALID(3765, 400, "有效期至须晚于今天"),
    /** 这份资格已经有一份还没有结论的到期复核。 */
    QUALIFICATION_RENEWAL_IN_PROGRESS(3766, 409, "已经有一份到期复核在审核中"),
    /** 上传的文件是空的、太大、类型不在允许的范围内，或者内容不是合法的 Base64。 */
    QUALIFICATION_MATERIAL_FILE_INVALID(3767, 400, "上传的文件不符合要求"),
    /** 清单项的内容不合要求：同组任选其一的没有写组名；改完以后钢材各大类或非钢材各大类一项启用的自产证明都没有了。 */
    QUALIFICATION_MATERIAL_ITEM_INVALID(3768, 400, "材料清单项的内容不符合要求"),
    /** 读到以后、更新之前，这一项被别人改了。 */
    QUALIFICATION_MATERIAL_ITEM_CONFLICT(3769, 409, "这一项刚刚被别人改过，请刷新后再试");

    private final int code;
    private final int httpStatus;
    private final String message;

    QualificationErrorCode(int code, int httpStatus, String message) {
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
