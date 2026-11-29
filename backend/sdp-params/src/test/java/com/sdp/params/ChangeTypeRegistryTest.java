package com.sdp.params;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.auth.Feature;
import com.sdp.common.error.BizException;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.SingleObjectChangeType;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** 登记变更类型：写得不对的登记不上，应用起不来。也是“登记一种新的变更类型要写多少代码”的例子。 */
class ChangeTypeRegistryTest {

    /** 一份规则一个对象的类型：继承基类，只要写构造器和内容检查。README 里的例子就是这个样子。 */
    private static final class ScaleTier extends SingleObjectChangeType {

        ScaleTier(String code, String prefix) {
            super(code, "规模档", prefix, ChangeAccess.of(Feature.OP_NS_DOWNSTREAM));
        }

        @Override
        protected String normalize(String rawValue) {
            if (!rawValue.strip().startsWith("[")) {
                throw new BizException(ParamErrorCode.VALUE_INVALID, "规模档要写成 JSON 数组");
            }
            return rawValue.strip();
        }
    }

    @Test
    void 登记以后按编码取得到_没登记的按没有这个对象报错() {
        ScaleTier tier = new ScaleTier("NS_SCALE_TIER", "TIER");
        ChangeTypeRegistry registry = new ChangeTypeRegistry(List.of(new PlatformParamChangeType(), tier));
        assertThat(registry.require("NS_SCALE_TIER")).isSameAs(tier);
        assertThat(registry.all()).extracting(ReviewableChangeType::code)
                .containsExactly(PlatformParams.CHANGE_TYPE, "NS_SCALE_TIER");
        for (String missing : new String[] {"NO_SUCH", "ns_scale_tier", "", null}) {
            assertThatThrownBy(() -> registry.require(missing)).isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).errorCode()).isEqualTo(ParamErrorCode.UNKNOWN_OBJECT);
        }
    }

    @Test
    void 顺序固定_平台参数在最前面_其余按编码排_不跟着登记的先后走() {
        ChangeTypeRegistry registry = new ChangeTypeRegistry(List.of(new ScaleTier("NS_SCALE_TIER", "TIER"),
                new ScaleTier("AWARD_RULE", "AWD"), new PlatformParamChangeType()));
        assertThat(registry.all()).extracting(ReviewableChangeType::code)
                .containsExactly(PlatformParams.CHANGE_TYPE, "AWARD_RULE", "NS_SCALE_TIER");
    }

    @Test
    void 一份规则一个对象的类型_基类给出的默认行为() {
        ScaleTier tier = new ScaleTier("NS_SCALE_TIER", "TIER");
        assertThat(tier.objectKeys()).containsExactly(SingleObjectChangeType.OBJECT_KEY);
        assertThat(tier.accesses()).containsExactly(ChangeAccess.of(Feature.OP_NS_DOWNSTREAM));
        assertThat(tier.objectName("default")).isEqualTo("规模档");
        assertThat(tier.normalize("default", " [1,2] ")).isEqualTo("[1,2]");
        assertThat(tier.reviewRequired("default")).isTrue();
        assertThat(tier.announces("default")).isFalse();
        assertThat(tier.minAnnounceDays("default", ChangeDirection.LOOSEN)).isZero();
        assertThat(tier.defaultValue("default")).isEqualTo(Optional.empty());
        assertThat(tier.auditValues()).isTrue();
        assertThatThrownBy(() -> tier.access("other")).isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode()).isEqualTo(ParamErrorCode.UNKNOWN_OBJECT);
        assertThatThrownBy(() -> tier.normalize("default", "{}")).isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode()).isEqualTo(ParamErrorCode.VALUE_INVALID);
    }

    @Test
    void 编码写得不对的登记不上() {
        for (String code : new String[] {"scale", "1TIER", "A", "NS-TIER", "A".repeat(33), "规模档"}) {
            assertThatThrownBy(() -> new ChangeTypeRegistry(List.of(new ScaleTier(code, "TIER"))))
                    .as(code).isInstanceOf(IllegalStateException.class).hasMessageContaining("编码");
        }
    }

    @Test
    void 申请编号前缀写得不对的登记不上() {
        for (String prefix : new String[] {"T", "tier", "TIER1", "ABCDEFGHI", "T-R"}) {
            assertThatThrownBy(() -> new ChangeTypeRegistry(List.of(new ScaleTier("NS_SCALE_TIER", prefix))))
                    .as(prefix).isInstanceOf(IllegalStateException.class).hasMessageContaining("前缀");
        }
    }

    @Test
    void 编码重复_前缀重复的登记不上() {
        assertThatThrownBy(() -> new ChangeTypeRegistry(
                List.of(new ScaleTier("NS_SCALE_TIER", "TIER"), new ScaleTier("NS_SCALE_TIER", "TIERB"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("编码重复");
        assertThatThrownBy(() -> new ChangeTypeRegistry(
                List.of(new ScaleTier("NS_SCALE_TIER", "TIER"), new ScaleTier("NS_OTHER", "TIER"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("前缀重复");
        // 平台参数的前缀是 CHG，别的类型不能再用
        assertThatThrownBy(() -> new ChangeTypeRegistry(
                List.of(new PlatformParamChangeType(), new ScaleTier("NS_SCALE_TIER", "CHG"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("前缀重复");
    }
}
