package com.sdp.enterprise.listing;

import com.sdp.common.error.ErrorCode;

/**
 * 上架、画像与经营大类的错误码，占用 x7xx 子段里后两位 70 到 89 的号（登记在 backend/README.md 的“上架、画像与经营大类”一节）。
 *
 * <p>提示会返回给调用方，不带企业名称和内部细节。
 */
public enum ListingErrorCode implements ErrorCode {

    LISTING_NOT_FOUND(3770, 404, "这家企业没有上架记录"),

    /** SM-05 里从现在的状态出发没有这条转换。 */
    LISTING_TRANSITION_NOT_ALLOWED(3771, 409, "当前的上架状态不允许这个操作"),

    /** 读到上架记录以后、更新之前，它被别的操作改了。 */
    LISTING_STATUS_CONFLICT(3772, 409, "上架情况刚刚被别的操作改过，请刷新后再试"),

    /** 申请上架的前提：准入申请已经通过。 */
    LISTING_ADMISSION_REQUIRED(3773, 409, "准入通过以后才能申请上架"),

    /** 申请上架不能选“不上架”；没有上架时只能选“不上架”。 */
    LISTING_MODE_INVALID(3774, 400, "上架方式不对"),

    /** “只对指定厂家可见”没有给名单、名单里有不存在或已失效的厂家、超过上限，或者别的方式给了名单。 */
    LISTING_TARGET_INVALID(3775, 400, "指定厂家的名单不对"),

    /** 切换上架方式要勾选“我已了解以上影响”，确认画像要勾选“我确认以上信息真实、与实际上传范围一致”。 */
    LISTING_CONFIRM_REQUIRED(3776, 400, "请先勾选确认"),

    /** 画像里只能申报启用且在受理范围内的经营大类。 */
    LISTING_CATEGORY_INVALID(3777, 400, "申报的经营大类不存在、已停用或不在受理范围内"),

    /** 主营大类没有标，或者标了不止一个（DN-129）。 */
    LISTING_MAIN_CATEGORY_INVALID(3778, 400, "须从申报的经营大类里标出一个主营大类"),

    /** 规模档分钢材、非钢材两项，各自在申报了那一类大类时必填、没有申报时不能填；非钢材的档要是现行的一档（DN-130）。 */
    LISTING_SCALE_BAND_INVALID(3779, 400, "规模档和申报的经营大类对不上，或者不是现行的档位"),

    /** 所在地要选到市，而且是启用的行政区划。 */
    LISTING_REGION_INVALID(3780, 400, "所在地不存在、已停用，或者没有选到市"),

    LISTING_BRAND_INVALID(3781, 400, "代理品牌不存在或已停用"),

    /** 审核不通过、运营下架都要写原因。 */
    LISTING_REASON_REQUIRED(3782, 400, "请填写原因"),

    /** 已经退出板块（或在退出冷静期）的企业不能申请上架，申请也不能通过。 */
    LISTING_ENTERPRISE_EXITED(3783, 409, "企业已经退出板块或正在退出，不能上架"),

    DECLARATION_CHECK_NOT_FOUND(3784, 404, "这家企业没有申报核对的结果"),

    /** 读到核对结果以后、更新之前，它被别的操作改了。 */
    DECLARATION_CHECK_CONFLICT(3785, 409, "申报核对的结果刚刚被别的操作改过，请刷新后再试"),

    /** 记录企业的说明时说明必填。 */
    DECLARATION_CHECK_NOTE_REQUIRED(3786, 400, "请填写说明"),

    /** 已经更正或者已经说明的，不再提醒、不再记录说明；下一次核对又对不上时会重新进入待跟进。 */
    DECLARATION_CHECK_CLOSED(3787, 409, "这家企业的申报核对已经结束跟进");

    private final int code;
    private final int httpStatus;
    private final String message;

    ListingErrorCode(int code, int httpStatus, String message) {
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
