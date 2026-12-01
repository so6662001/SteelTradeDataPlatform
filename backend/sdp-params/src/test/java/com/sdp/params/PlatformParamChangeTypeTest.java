package com.sdp.params;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.ChangeCheck;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.ParamConstraint;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** 平台参数这一种变更类型：每个登记的参数都照定义来。 */
class PlatformParamChangeTypeTest {

    private final PlatformParamChangeType type = new PlatformParamChangeType();

    @Test
    void 每个登记的参数都是一个对象_归哪项功能管_要不要复核和公告都照定义() {
        assertThat(type.code()).isEqualTo(PlatformParams.CHANGE_TYPE);
        assertThat(type.objectKeys()).containsExactlyElementsOf(
                PlatformParams.all().stream().map(ParamDefinition::code).toList());
        for (ParamDefinition definition : PlatformParams.all()) {
            String key = definition.code();
            assertThat(type.access(key)).isEqualTo(ChangeAccess.of(definition.feature()));
            assertThat(type.objectName(key)).isEqualTo(definition.name());
            assertThat(type.reviewRequired(key)).isEqualTo(definition.reviewRequired());
            assertThat(type.announces(key)).isEqualTo(definition.announce());
            assertThat(type.defaultValue(key)).contains(definition.defaultValue());
            assertThat(type.normalize(key, " " + definition.defaultValue() + " ")).isEqualTo(definition.defaultValue());
            assertThat(type.describe(key, definition.defaultValue())).isEqualTo(definition.label(definition.defaultValue()));
        }
        assertThat(type.accesses()).isEqualTo(PlatformParams.all().stream()
                .map(definition -> ChangeAccess.of(definition.feature())).collect(Collectors.toSet()));
        assertThat(type.auditValues()).isTrue();
    }

    @Test
    void 没登记的编码按没有这个对象报错() {
        assertThatThrownBy(() -> type.access("disclosure.noSuch")).isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode()).isEqualTo(ParamErrorCode.UNKNOWN_OBJECT);
        assertThatThrownBy(() -> type.normalize("DISCLOSURE.K", "5")).isInstanceOf(BizException.class);
    }

    @Test
    void 取值不合要求_说明里带着允许的范围() {
        assertThatThrownBy(() -> type.normalize("disclosure.k", "2")).isInstanceOf(BizException.class)
                .satisfies(e -> {
                    assertThat(((BizException) e).errorCode()).isEqualTo(ParamErrorCode.VALUE_INVALID);
                    assertThat(e.getMessage()).contains(PlatformParams.DISCLOSURE_K.min())
                            .contains(PlatformParams.DISCLOSURE_K.max());
                });
        // 读不懂的值，给人看的写法里还是那个值，不报错
        assertThat(type.describe("disclosure.k", "abc")).contains("abc");
    }

    @Test
    void 要公告的参数_只有明确是收紧的可以不提前_放宽和说不清方向的至少提前七天() {
        for (ParamDefinition definition : PlatformParams.all()) {
            for (ChangeDirection direction : ChangeDirection.values()) {
                int expected = definition.announce() && direction != ChangeDirection.TIGHTEN ? 7 : 0;
                assertThat(type.minAnnounceDays(definition.code(), direction))
                        .as(definition.code() + " " + direction).isEqualTo(expected);
            }
        }
        // k 调高是收紧，调低是放宽
        assertThat(type.direction("disclosure.k", "5", "6")).isEqualTo(ChangeDirection.TIGHTEN);
        assertThat(type.direction("disclosure.k", "5", "4")).isEqualTo(ChangeDirection.LOOSEN);
        assertThat(type.direction("disclosure.k", null, "4")).isEqualTo(ChangeDirection.ADJUST);
    }

    /** 假的“现行值、在途值”。 */
    private static ChangeCheck check(String key, String value, Map<String, String> current,
            Map<String, String> inFlight) {
        return new ChangeCheck() {
            @Override
            public String objectKey() {
                return key;
            }

            @Override
            public String newValue() {
                return value;
            }

            @Override
            public Optional<String> currentOf(String other) {
                return Optional.ofNullable(current.get(other));
            }

            @Override
            public Optional<String> inFlightOf(String other) {
                return Optional.ofNullable(inFlight.get(other));
            }
        };
    }

    @Test
    void 每条约束_两边都试_和现行值在途值都要满足_读不到读不懂另一个参数的值算不满足() {
        assertThat(PlatformParams.constraints()).isNotEmpty();
        for (ParamConstraint constraint : PlatformParams.constraints()) {
            String lower = constraint.lower().code();
            String upper = constraint.upper().code();
            String low = constraint.lower().defaultValue();
            BigDecimal lowDefault = constraint.lower().asDecimal(low);
            BigDecimal highDefault = constraint.upper().asDecimal(constraint.upper().defaultValue());
            // 默认值本身要满足约束。两个默认值可以相等：最小回补批量的默认值等于 k（需求文档 V0.14）
            assertThat(lowDefault).isLessThanOrEqualTo(highDefault);
            // 下面的步骤要一小一大两个值：默认值相等的，较大的一方取默认值加一
            String high = lowDefault.compareTo(highDefault) < 0 ? constraint.upper().defaultValue()
                    : highDefault.add(BigDecimal.ONE).toPlainString();
            assertThat(lowDefault).isLessThan(constraint.upper().asDecimal(high));
            Map<String, String> none = Map.of();

            // 较小的一方改成和较大的一方相等：可以；较大的一方的在途值更小：不行
            type.check(check(lower, high, others(constraint, constraint.lower(), high), none));
            assertConflict(check(lower, high, others(constraint, constraint.lower(), high), Map.of(upper, low)),
                    constraint);
            // 较大的一方降到和较小的一方相等：可以；较小的一方有一条在途的更大的值：不行
            type.check(check(upper, low, others(constraint, constraint.upper(), low), none));
            assertConflict(check(upper, low, others(constraint, constraint.upper(), low), Map.of(lower, high)),
                    constraint);
            // 现行值就不满足
            assertConflict(check(upper, low, others(constraint, constraint.upper(), high), none), constraint);
            assertConflict(check(lower, high, others(constraint, constraint.lower(), low), none), constraint);
            // 另一个参数的现行值读不到、读不懂
            Map<String, String> missing = others(constraint, constraint.lower(), high);
            missing.remove(upper);
            assertConflict(check(lower, low, missing, none), constraint);
            Map<String, String> broken = others(constraint, constraint.lower(), "abc");
            assertConflict(check(lower, low, broken, none), constraint);
            // 另一个参数的在途值读不懂
            assertConflict(check(lower, low, others(constraint, constraint.lower(), high), Map.of(upper, "abc")),
                    constraint);
        }
    }

    /**
     * 改 changed 这个参数时，别的参数的现行值：这条约束里的另一个参数取 partnerValue；
     * changed 还在别的约束里的，那些约束的另一方取到不碍事的一头，免得别的约束先报错。
     */
    private static Map<String, String> others(ParamConstraint constraint, ParamDefinition changed,
            String partnerValue) {
        Map<String, String> current = new HashMap<>();
        for (ParamConstraint each : PlatformParams.constraints()) {
            if (!each.involves(changed)) {
                continue;
            }
            ParamDefinition other = each.other(changed);
            if (each.equals(constraint)) {
                current.put(other.code(), partnerValue);
            } else {
                current.put(other.code(), each.upper().equals(other) ? other.max() : other.min());
            }
        }
        return current;
    }

    @Test
    void 不在任何约束里的参数_不用查别的参数() {
        type.check(check("ingest.batchMaxRows", "4000", Map.of(), Map.of()));
    }

    private void assertConflict(ChangeCheck check, ParamConstraint constraint) {
        assertThatThrownBy(() -> type.check(check)).isInstanceOf(BizException.class).satisfies(e -> {
            assertThat(((BizException) e).errorCode()).isEqualTo(ParamErrorCode.CONSTRAINT_CONFLICT);
            assertThat(e.getMessage()).isEqualTo(constraint.message());
        });
    }
}
