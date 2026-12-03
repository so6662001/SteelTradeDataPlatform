package com.sdp.params;

import com.sdp.common.error.BizException;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 登记了的“可复核的变更类型”。应用里每个 {@link ReviewableChangeType} 组件都会被收进来；
 * 编码、申请编号前缀写得不对或者重复，应用起不来。
 *
 * <p>顺序是固定的：平台参数在最前面，其余按编码排。不跟着组件登记的先后走，页面上的顺序才不会因为多装了一个模块就变。
 */
public final class ChangeTypeRegistry {

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{1,31}");
    private static final Pattern PREFIX = Pattern.compile("[A-Z]{2,8}");

    private final Map<String, ReviewableChangeType> types = new LinkedHashMap<>();
    private final List<ParamChangeFollowUp> followUps;

    public ChangeTypeRegistry(Collection<? extends ReviewableChangeType> types) {
        this(types, List.of());
    }

    /**
     * @param followUps 变更生效时要跟着改别的内容的组件（{@link ParamChangeFollowUp}），按给的顺序调用
     */
    public ChangeTypeRegistry(Collection<? extends ReviewableChangeType> types,
            Collection<? extends ParamChangeFollowUp> followUps) {
        this.followUps = List.copyOf(followUps);
        Map<String, String> prefixes = new LinkedHashMap<>();
        List<ReviewableChangeType> ordered = new ArrayList<>(types);
        ordered.sort(Comparator
                .comparing((ReviewableChangeType type) -> !PlatformParams.CHANGE_TYPE.equals(type.code()))
                .thenComparing(type -> type.code() == null ? "" : type.code()));
        for (ReviewableChangeType type : ordered) {
            String code = type.code();
            if (code == null || !CODE.matcher(code).matches()) {
                throw new IllegalStateException("变更类型的编码只能是大写字母、数字、下划线，最长 32 个字符：" + code);
            }
            if (type.numberPrefix() == null || !PREFIX.matcher(type.numberPrefix()).matches()) {
                throw new IllegalStateException("变更类型 " + code + " 的申请编号前缀只能是 2 到 8 个大写字母");
            }
            if (type.label() == null || type.label().isBlank()) {
                throw new IllegalStateException("变更类型 " + code + " 没有名称");
            }
            if (this.types.putIfAbsent(code, type) != null) {
                throw new IllegalStateException("变更类型的编码重复：" + code);
            }
            String other = prefixes.putIfAbsent(type.numberPrefix(), code);
            if (other != null) {
                // 申请编号全局唯一，两个类型用同一个前缀会互相占当日的序号
                throw new IllegalStateException("变更类型 " + code + " 和 " + other + " 的申请编号前缀重复");
            }
            if (type.accesses().isEmpty()) {
                throw new IllegalStateException("变更类型 " + code + " 没有说明归哪项功能管：objectKeys() 为空时要实现 accesses()");
            }
        }
    }

    /** 按编码取；没有登记的按“没有这个变更对象”报错。 */
    public ReviewableChangeType require(String code) {
        ReviewableChangeType type = code == null ? null : types.get(code);
        if (type == null) {
            throw new BizException(ParamErrorCode.UNKNOWN_OBJECT);
        }
        return type;
    }

    public List<ReviewableChangeType> all() {
        return new ArrayList<>(types.values());
    }

    /** 提交时的影响说明：管这个对象的各个组件算出来的并在一起；没有组件管、或者都说没有时为 null。 */
    public ParamChangeImpact impactAtSubmit(String paramType, String objectKey, String beforeValue,
            String afterValue) {
        ParamChangeImpact impact = null;
        for (ParamChangeFollowUp followUp : followUps) {
            if (followUp.appliesTo(paramType, objectKey)) {
                impact = ParamChangeImpact.merge(impact, followUp.impactAtSubmit(objectKey, beforeValue, afterValue));
            }
        }
        return impact;
    }

    /** 变更生效的事务里：让管这个对象的各个组件把该跟着改的改掉，返回实际改了什么；没有为 null。 */
    public ParamChangeImpact onActivated(ParamChange change, int versionNo, LocalDateTime now) {
        ParamChangeImpact applied = null;
        for (ParamChangeFollowUp followUp : followUps) {
            if (followUp.appliesTo(change.paramType(), change.objectKey())) {
                applied = ParamChangeImpact.merge(applied, followUp.onActivated(change, versionNo, now));
            }
        }
        return applied;
    }
}
