package com.sdp.params;

import com.sdp.common.error.BizException;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.ChangeCheck;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.ParamConstraint;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import java.util.List;
import java.util.Optional;

/**
 * 平台参数（PRD 08 第 7 节的键值型参数）这一种可复核的变更类型。一个参数是一个对象，对象键是参数编码；
 * 归哪项功能管、要不要复核、要不要公告都照 {@link PlatformParams} 里的定义。
 */
public final class PlatformParamChangeType implements ReviewableChangeType {

    @Override
    public String code() {
        return PlatformParams.CHANGE_TYPE;
    }

    @Override
    public String label() {
        return "平台参数";
    }

    @Override
    public String numberPrefix() {
        return "CHG";
    }

    @Override
    public List<String> objectKeys() {
        return PlatformParams.all().stream().map(ParamDefinition::code).toList();
    }

    @Override
    public ChangeAccess access(String objectKey) {
        return ChangeAccess.of(definition(objectKey).feature());
    }

    @Override
    public String objectName(String objectKey) {
        return definition(objectKey).name();
    }

    @Override
    public String normalize(String objectKey, String rawValue) {
        ParamDefinition definition = definition(objectKey);
        try {
            return definition.normalize(rawValue);
        } catch (IllegalArgumentException e) {
            // 说明是给提交的人看的：哪里不合要求、允许的范围是什么
            throw new BizException(ParamErrorCode.VALUE_INVALID, e.getMessage(), e);
        }
    }

    @Override
    public String describe(String objectKey, String value) {
        ParamDefinition definition = definition(objectKey);
        try {
            return definition.label(value);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    @Override
    public Optional<String> defaultValue(String objectKey) {
        return Optional.of(definition(objectKey).defaultValue());
    }

    @Override
    public boolean reviewRequired(String objectKey) {
        return definition(objectKey).reviewRequired();
    }

    @Override
    public ChangeDirection direction(String objectKey, String before, String after) {
        return before == null ? ChangeDirection.ADJUST : definition(objectKey).direction(before, after);
    }

    @Override
    public boolean announces(String objectKey) {
        return definition(objectKey).announce();
    }

    /**
     * 只有明确是收紧的变更可以不提前；放宽的、说不清方向的（改粒度、改区间这类）都按放宽对待，
     * 至少提前 {@link PlatformParams#LOOSEN_ANNOUNCE_MIN_DAYS} 天〔自行决定：从严〕。
     */
    @Override
    public int minAnnounceDays(String objectKey, ChangeDirection direction) {
        if (!definition(objectKey).announce() || direction == ChangeDirection.TIGHTEN) {
            return 0;
        }
        return PlatformParams.LOOSEN_ANNOUNCE_MIN_DAYS;
    }

    /**
     * 参数之间的约束（例如单元格门槛不能高于数据池门槛）。和另一个参数此刻生效的值、在途的值都要满足：
     * 这样不管两条变更谁先生效，任何时刻生效的一组值都满足约束。
     */
    @Override
    public void check(ChangeCheck check) {
        ParamDefinition definition = definition(check.objectKey());
        for (ParamConstraint constraint : PlatformParams.constraints()) {
            if (!constraint.involves(definition)) {
                continue;
            }
            String other = constraint.other(definition).code();
            Optional<String> current = check.currentOf(other);
            Optional<String> inFlight = check.inFlightOf(other);
            boolean ok = current.map(value -> holds(constraint, definition, check.newValue(), value)).orElse(false)
                    && inFlight.map(value -> holds(constraint, definition, check.newValue(), value)).orElse(true);
            if (!ok) {
                throw new BizException(ParamErrorCode.CONSTRAINT_CONFLICT, constraint.message());
            }
        }
    }

    /** 另一个参数的值读不懂时算不满足：说不清满不满足的时候不放行。 */
    private static boolean holds(ParamConstraint constraint, ParamDefinition definition, String value,
            String otherValue) {
        try {
            return constraint.holds(definition, value, otherValue);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static ParamDefinition definition(String objectKey) {
        return PlatformParams.find(objectKey).orElseThrow(() -> new BizException(ParamErrorCode.UNKNOWN_OBJECT));
    }
}
