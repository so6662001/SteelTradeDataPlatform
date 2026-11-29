package com.sdp.common.auth;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 矩阵里的一个格子：某个角色对某项功能有什么权限。
 *
 * <p>五种写法，和 PRD 01 第 3.4 节一一对应：
 * <ul>
 *   <li>空白：{@link #NONE}</li>
 *   <li>○：{@link #READ}</li>
 *   <li>●：{@link #OPERATE}；带附注的 ●（受配额、不含业务数值、默认）：{@link #operate(GrantNote)}</li>
 *   <li>●（申请）这类限定了动作的：{@link #operateOnly(FeatureAction...)}，只能做列出的动作</li>
 *   <li>经授权：{@link #BY_AUTHORIZATION}。角色本身不带这项权限，要企业管理员另外授给具体的成员（AUTH-07），
 *       授权记录由后面的业务任务存；在这之前一律按没有权限处理</li>
 * </ul>
 */
public final class Grant {

    public static final Grant NONE = new Grant(null, Set.of(), null, false);
    public static final Grant READ = new Grant(AccessLevel.READ, Set.of(), null, false);
    public static final Grant OPERATE = new Grant(AccessLevel.OPERATE, Set.of(), null, false);
    public static final Grant BY_AUTHORIZATION = new Grant(null, Set.of(), null, true);

    private final AccessLevel level;
    private final Set<FeatureAction> onlyActions;
    private final GrantNote note;
    private final boolean byAuthorization;

    private Grant(AccessLevel level, Set<FeatureAction> onlyActions, GrantNote note, boolean byAuthorization) {
        this.level = level;
        this.onlyActions = onlyActions;
        this.note = note;
        this.byAuthorization = byAuthorization;
    }

    /** 可操作，带一个不限制动作的附注。 */
    public static Grant operate(GrantNote note) {
        if (note == null) {
            throw new IllegalArgumentException("note 不能为空");
        }
        return new Grant(AccessLevel.OPERATE, Set.of(), note, false);
    }

    /** 可操作，但只能做列出的动作。 */
    public static Grant operateOnly(FeatureAction... actions) {
        if (actions.length == 0 || Arrays.asList(actions).contains(FeatureAction.ANY)) {
            throw new IllegalArgumentException("要列出具体的动作");
        }
        return new Grant(AccessLevel.OPERATE,
                Collections.unmodifiableSet(EnumSet.copyOf(Arrays.asList(actions))), null, false);
    }

    /** 权限程度；没有权限（空白、经授权）时为 null。 */
    public AccessLevel level() {
        return level;
    }

    /** 被限定只能做的动作；空集合表示不限定。 */
    public Set<FeatureAction> onlyActions() {
        return onlyActions;
    }

    /** 附注；没有时为 null。 */
    public GrantNote note() {
        return note;
    }

    /** 是不是“经授权”的格子。 */
    public boolean byAuthorization() {
        return byAuthorization;
    }

    /** 能不能看（○ 或 ●）。 */
    public boolean canRead() {
        return level != null;
    }

    /**
     * 这个格子够不够做一件事。
     *
     * @param required 要求的程度
     * @param action   要做的动作；{@link FeatureAction#ANY} 表示没有指明
     */
    public boolean permits(AccessLevel required, FeatureAction action) {
        if (level == null || !level.covers(required)) {
            return false;
        }
        if (required == AccessLevel.READ) {
            return true;
        }
        if (onlyActions.isEmpty()) {
            return true;
        }
        // 这个角色只能做个别动作：接口没有指明动作时不放行，免得“只能申请”的人做了“复核”
        return action != FeatureAction.ANY && onlyActions.contains(action);
    }

    /** PRD 矩阵里这一格的写法（不含表示“PRD 细化”的星号）。 */
    public String prdText() {
        if (byAuthorization) {
            return "经授权";
        }
        if (level == null) {
            return "";
        }
        if (level == AccessLevel.READ) {
            return "○";
        }
        if (note != null) {
            return "●（" + note.label() + "）";
        }
        if (!onlyActions.isEmpty()) {
            return "●（" + onlyActions.stream().map(FeatureAction::label).collect(Collectors.joining("、")) + "）";
        }
        return "●";
    }

    @Override
    public String toString() {
        return prdText().isEmpty() ? "（空白）" : prdText();
    }
}
