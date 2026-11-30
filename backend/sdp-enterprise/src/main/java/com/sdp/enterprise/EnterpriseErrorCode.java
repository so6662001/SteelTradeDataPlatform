package com.sdp.enterprise;

import com.sdp.common.error.ErrorCode;

/**
 * 企业与购买主体的错误码，占用 x6xx 子段里后两位 60 到 99 的号（登记在 backend/README.md 的“企业与购买主体”一节）。
 *
 * <p>提示会返回给调用方，不带企业名称和内部细节。企业没有通过货袋子的企业认证用端口的 3281，这里不重复定义。
 */
public enum EnterpriseErrorCode implements ErrorCode {

    /** 这家企业在本板块还没有档案。 */
    ENTERPRISE_NOT_FOUND(3660, 404, "企业还没有板块档案"),

    /** 只有有下游身份的企业才有板块状态。 */
    NOT_DOWNSTREAM_ENTERPRISE(3661, 409, "这家企业没有下游身份，没有板块状态"),

    /** SM-04 里没有这条转换，或者这一方不能触发它。 */
    SECTOR_TRANSITION_NOT_ALLOWED(3662, 409, "企业当前的板块状态不允许这个操作"),

    /** 读到状态以后、更新之前，状态被别的操作改了。 */
    SECTOR_STATUS_CONFLICT(3663, 409, "企业的板块状态刚刚被别的操作改过，请刷新后再试"),

    /** 企业管理员暂停之前要先阅读影响提示（SM-04 的条件）。 */
    PAUSE_IMPACT_NOT_ACKNOWLEDGED(3664, 409, "暂停之前须先阅读并确认影响提示"),

    /** 运营暂停、恢复板块服务必须写明依据。 */
    OPERATOR_REASON_REQUIRED(3665, 400, "须写明依据"),

    /** 运营暂停的要运营恢复，企业自己暂停的要企业管理员恢复。 */
    RESUME_BY_OTHER_PARTY(3666, 409, "这次暂停不是由这一方发起的，不能由这一方恢复"),

    /** 冷静期没结束，不能办结退出。 */
    COOLING_OFF_NOT_ENDED(3667, 409, "退出冷静期还没有结束"),

    /** 冷静期已经结束，不能撤回。 */
    COOLING_OFF_ENDED(3668, 409, "退出冷静期已经结束，不能撤回"),

    /** 读到档案以后、更新之前，档案被别的操作改了。 */
    ENTERPRISE_PROFILE_CONFLICT(3669, 409, "企业档案刚刚被别的操作改过，请刷新后再试"),

    BUYER_NOT_FOUND(3670, 404, "购买主体不存在"),

    /** 只有有上游身份的企业才有购买主体。 */
    NOT_UPSTREAM_ENTERPRISE(3671, 409, "这家企业没有上游身份，没有购买主体"),

    AFFILIATION_NOT_FOUND(3672, 404, "关联关系不存在"),

    /** 一家企业同一时间只能归并在一个购买主体下，待复核的也算。 */
    AFFILIATION_ALREADY_OPEN(3673, 409, "这家企业已经登记在一个购买主体下，须先解除原来的关联关系"),

    /** 本部企业不能再登记成自己这个购买主体的关联企业。 */
    AFFILIATION_OF_PRINCIPAL(3674, 409, "购买主体的本部企业不能登记为它自己的关联企业"),

    /** 集团不套集团：有关联企业的本部不能再归并进别的购买主体，已经被归并的企业名下也不能再挂关联企业。 */
    AFFILIATION_NESTED(3675, 409, "集团之间不能层层归并，须先解除原有的关联关系"),

    AFFILIATION_STATE_NOT_ALLOWED(3676, 409, "这条关联关系当前的状态不允许这个操作"),

    /** 登记和复核要由两个人完成。 */
    AFFILIATION_REVIEW_BY_REGISTRANT(3677, 409, "复核人不能是登记人"),

    /** 购买主体已经归并进了别的购买主体，不能再往它下面登记关联企业。 */
    BUYER_NOT_ACTIVE(3678, 409, "购买主体已经归并到别的购买主体下，不能办理这个操作"),

    /** 统一社会信用代码已经在另一家企业的档案上。 */
    CREDIT_CODE_OCCUPIED(3679, 409, "统一社会信用代码已经登记在另一家企业名下"),

    /** 一个购买主体下登记的关联企业到上限了。 */
    TOO_MANY_AFFILIATES(3680, 409, "这个购买主体下登记的关联企业已经到上限"),

    /** 运营暂停板块服务有开关，默认不启用（PRD 09 第 6.4 节第 1 条：定下来之前不建议启用）。 */
    OPERATOR_PAUSE_DISABLED(3681, 409, "运营暂停板块服务还没有启用"),

    /** 限流配额只能在页面给的范围里调，或者填平台默认值。 */
    INGEST_QUOTA_OUT_OF_RANGE(3682, 400, "限流配额的取值超出允许的范围"),

    /** 读到配额以后、更新之前，配额被别的操作改了。 */
    INGEST_QUOTA_CONFLICT(3683, 409, "限流配额刚刚被别的操作改过，请刷新后再试"),

    INGEST_QUOTA_UNCHANGED(3684, 409, "限流配额和现在的取值一样，没有变化"),

    /** 新增关联企业时填的企业名称，和这个统一社会信用代码的企业档案上的名称不一样。 */
    AFFILIATE_NAME_MISMATCH(3685, 409, "企业名称和统一社会信用代码对不上"),

    /** 给下游企业登记关联关系时，按填的名称找不到集团的本部企业。 */
    GROUP_ENTERPRISE_NOT_FOUND(3686, 404, "按这个名称找不到企业"),

    /** 按名称找到不止一家，没法确定是哪一家。 */
    GROUP_ENTERPRISE_AMBIGUOUS(3687, 409, "有不止一家企业叫这个名称，请改为在购买主体下新增关联企业"),

    /** 应用没有接入企业认证端口，建档这类要核对认证的操作办不了。 */
    CERTIFICATION_NOT_CONNECTED(5660, 503, "企业认证服务没有接入，暂时不能办理");

    private final int code;
    private final int httpStatus;
    private final String message;

    EnterpriseErrorCode(int code, int httpStatus, String message) {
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
