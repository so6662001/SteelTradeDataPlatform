package com.sdp.masterdata.change;

import com.sdp.common.error.BizException;
import java.util.Arrays;
import java.util.Optional;

/**
 * SM-25 的十二条转换，状态名、转换、由什么触发都照 PRD 04 的状态图。from 为 null 是“从无到有”，to 为 null 是“到此为止”。
 * 状态图以外的转换一律不允许：{@link #require} 找不到就按“状态不能这样操作”报错。
 */
public enum MasterChangeTransition {

    CREATE(null, MasterChangeStatus.DRAFT, "编辑并保存"),
    ASSESS(MasterChangeStatus.DRAFT, MasterChangeStatus.ASSESSING, "查看影响评估"),
    BACK_TO_EDIT(MasterChangeStatus.ASSESSING, MasterChangeStatus.DRAFT, "返回修改"),
    SUBMIT(MasterChangeStatus.ASSESSING, MasterChangeStatus.IN_REVIEW, "填写原因和生效日期后提交"),
    DISCARD(MasterChangeStatus.DRAFT, null, "放弃"),
    APPROVE(MasterChangeStatus.IN_REVIEW, MasterChangeStatus.PENDING_EFFECTIVE, "另一人复核通过"),
    REJECT(MasterChangeStatus.IN_REVIEW, MasterChangeStatus.REJECTED, "复核驳回"),
    WITHDRAW(MasterChangeStatus.IN_REVIEW, MasterChangeStatus.WITHDRAWN, "提交人撤回"),
    REOPEN_REJECTED(MasterChangeStatus.REJECTED, MasterChangeStatus.DRAFT, "修改后重新提交"),
    REOPEN_WITHDRAWN(MasterChangeStatus.WITHDRAWN, MasterChangeStatus.DRAFT, "修改后重新提交"),
    ACTIVATE(MasterChangeStatus.PENDING_EFFECTIVE, MasterChangeStatus.EFFECTIVE, "到生效日期，下发字典"),
    END(MasterChangeStatus.EFFECTIVE, null, "");

    private final MasterChangeStatus from;
    private final MasterChangeStatus to;
    private final String trigger;

    MasterChangeTransition(MasterChangeStatus from, MasterChangeStatus to, String trigger) {
        this.from = from;
        this.to = to;
        this.trigger = trigger;
    }

    public MasterChangeStatus from() {
        return from;
    }

    public MasterChangeStatus to() {
        return to;
    }

    public String trigger() {
        return trigger;
    }

    /** 状态图里有没有从 from 到 to 的转换。 */
    public static Optional<MasterChangeTransition> find(MasterChangeStatus from, MasterChangeStatus to) {
        return Arrays.stream(values()).filter(t -> t.from == from && t.to == to).findFirst();
    }

    /** 现在的状态做不做得了这个转换；做不了按 3802 报错，提示里写明现在是什么状态。 */
    public void require(MasterChangeStatus current) {
        if (current != from) {
            throw new BizException(MasterChangeErrorCode.STATUS_INVALID,
                    MasterChangeErrorCode.STATUS_INVALID.message() + "：现在是“" + current.label() + "”");
        }
    }
}
