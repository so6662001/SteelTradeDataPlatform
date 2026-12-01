package com.sdp.access.rule;

import com.sdp.common.error.BizException;
import java.util.List;
import java.util.Optional;

/**
 * 上传条件规则版本的状态机（PRD 04 的 SM-09）。七条转换，一条不多一条不少：
 *
 * <pre>
 * （没有）  --新建或基于历史版本编辑--&gt;           草稿
 * 草稿      --试算后保存，生效时间在将来--&gt;       待生效
 * 草稿      --试算后保存，立即生效--&gt;             生效中
 * 待生效    --到生效时间（系统）--&gt;               生效中
 * 待生效    --取消待生效--&gt;                       草稿
 * 生效中    --新版本生效（系统）--&gt;               已失效
 * 已失效    --回滚，以该版本内容新建草稿--&gt;       草稿
 * </pre>
 *
 * 回滚不是把旧版本改回生效：已失效的那一行不动，另出一份内容相同的草稿，试算、保存以后成为新版本（PRD 细化）。
 * 草稿还是草稿时改它的内容不是状态转换。
 */
public final class UploadRuleStateMachine {

    /**
     * 一条转换。
     *
     * @param from 从哪个状态出发；新建草稿时还没有这个版本，为 null
     */
    public record Transition(UploadRuleStatus from, UploadRuleAction action, UploadRuleStatus to) {
    }

    private static final List<Transition> TRANSITIONS = List.of(
            new Transition(null, UploadRuleAction.EDIT, UploadRuleStatus.DRAFT),
            new Transition(UploadRuleStatus.DRAFT, UploadRuleAction.SAVE_SCHEDULED, UploadRuleStatus.PENDING),
            new Transition(UploadRuleStatus.DRAFT, UploadRuleAction.SAVE_NOW, UploadRuleStatus.ACTIVE),
            new Transition(UploadRuleStatus.PENDING, UploadRuleAction.ACTIVATE, UploadRuleStatus.ACTIVE),
            new Transition(UploadRuleStatus.PENDING, UploadRuleAction.CANCEL, UploadRuleStatus.DRAFT),
            new Transition(UploadRuleStatus.ACTIVE, UploadRuleAction.RETIRE, UploadRuleStatus.RETIRED),
            new Transition(UploadRuleStatus.RETIRED, UploadRuleAction.ROLLBACK, UploadRuleStatus.DRAFT));

    private UploadRuleStateMachine() {
    }

    public static List<Transition> transitions() {
        return TRANSITIONS;
    }

    /** 从这个状态做这个动作会到哪个状态；没有这条转换时为空。from 为 null 表示还没有这个版本。 */
    public static Optional<UploadRuleStatus> next(UploadRuleStatus from, UploadRuleAction action) {
        return TRANSITIONS.stream().filter(t -> t.from() == from && t.action() == action).map(Transition::to)
                .findFirst();
    }

    /** 同上，没有这条转换时报 3962。 */
    public static UploadRuleStatus require(UploadRuleStatus from, UploadRuleAction action) {
        return next(from, action)
                .orElseThrow(() -> new BizException(UploadRuleErrorCode.UPLOAD_RULE_TRANSITION_NOT_ALLOWED));
    }

    public static boolean allowed(UploadRuleStatus from, UploadRuleAction action) {
        return next(from, action).isPresent();
    }
}
