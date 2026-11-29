package com.sdp.common.params;

import com.sdp.common.error.BizException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 某一时刻读到的整套平台参数：每个登记的参数此刻生效的取值。不可变。
 *
 * <p>要在一段处理里前后一致地用参数（一次聚合批次、一次达标评定），在开始时取一份快照，全程用它，
 * 并把 {@link #revision()} 记进结果里，以后查得到当时用的是哪一版参数。
 *
 * <p>库里某个参数的值不认识（不合类型、超出取值范围）时，取这个参数会抛
 * {@link ParamErrorCode#PARAMS_UNAVAILABLE}：不拿默认值顶替，披露门槛不能因为读不懂而变成别的值。
 */
public final class ParamSnapshot {

    private final Map<String, EffectiveParam> values;
    private final Map<String, String> unreadable;
    private final int revision;
    private final LocalDateTime loadedAt;

    /**
     * @param values     能读懂的参数，键是参数编码；登记的每个参数要么在这里，要么在 unreadable 里
     * @param unreadable 库里的值不认识的参数，键是参数编码，值是原因（只进日志，不给调用方）
     */
    public ParamSnapshot(Map<String, EffectiveParam> values, Map<String, String> unreadable, LocalDateTime loadedAt) {
        this.values = Map.copyOf(values);
        this.unreadable = Map.copyOf(unreadable);
        this.loadedAt = loadedAt;
        int sum = 0;
        for (EffectiveParam value : values.values()) {
            sum += value.versionNo();
        }
        this.revision = sum;
    }

    /** 一个参数此刻生效的取值和版本。 */
    public EffectiveParam get(ParamDefinition definition) {
        EffectiveParam value = values.get(definition.code());
        if (value == null) {
            throw new BizException(ParamErrorCode.PARAMS_UNAVAILABLE);
        }
        return value;
    }

    public String text(ParamDefinition definition) {
        return get(definition).value();
    }

    public int intValue(ParamDefinition definition) {
        return definition.asInt(text(definition));
    }

    public BigDecimal decimal(ParamDefinition definition) {
        return definition.asDecimal(text(definition));
    }

    /** 选项类参数的取值（选项的编码）。 */
    public String choice(ParamDefinition definition) {
        return definition.asChoice(text(definition));
    }

    public LocalTime time(ParamDefinition definition) {
        return definition.asTime(text(definition));
    }

    public List<Integer> intList(ParamDefinition definition) {
        return definition.asIntList(text(definition));
    }

    /**
     * 整套参数的版本号：各参数生效过的变更次数之和，每生效一条变更加一。库里有读不懂的参数时，
     * 那个参数不计入，所以这时的版本号不要拿来和别的快照比。
     */
    public int revision() {
        return revision;
    }

    /** 这份快照是什么时候从库里读的。 */
    public LocalDateTime loadedAt() {
        return loadedAt;
    }

    /** 库里的值读不懂的参数编码。正常情况下是空的。 */
    public Set<String> unreadableCodes() {
        return unreadable.keySet();
    }
}
