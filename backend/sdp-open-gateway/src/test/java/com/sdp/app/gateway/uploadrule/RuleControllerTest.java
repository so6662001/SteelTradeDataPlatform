package com.sdp.app.gateway.uploadrule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.UploadRuleGatewayReader;
import com.sdp.access.gateway.UploadRuleGatewayReader.Condition;
import com.sdp.access.gateway.UploadRuleGatewayReader.EffectiveRule;
import com.sdp.access.gateway.UploadSettingGatewayReader;
import com.sdp.access.gateway.UploadSettingGatewayReader.PriceUpload;
import com.sdp.access.gateway.UploadSettingGatewayReader.Setting;
import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.app.gateway.web.RuleController;
import com.sdp.app.gateway.web.RuleController.OpenRuleEffective;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 生效规则拉取的处理方法本身（不起网关）：参数怎么认、问只读入口时带的是什么、结果怎么转成对外的样子。
 * 带签名走 HTTP、读真的表的在 RuleOpenApiIT 里。
 */
class RuleControllerTest {

    private static final OpenCaller CALLER = new OpenCaller(9_657_900L, 9_657_900_001L, "ak_test_rul", AccessEnv.PROD,
            "SRC-HQ");

    /** 记下被问的是什么，照给定的答。 */
    private static final class FixedRules extends UploadRuleGatewayReader {

        private final EffectiveRule answer;
        private final List<String> asked = new ArrayList<>();

        FixedRules(EffectiveRule answer) {
            super(null);
            this.answer = answer;
        }

        @Override
        public EffectiveRule effective(long enterpriseId, String dataType, boolean dailySummary, LocalDateTime at) {
            asked.add(enterpriseId + " " + dataType + " " + dailySummary + " " + at);
            return answer;
        }
    }

    /** 这个来源系统今天用的粒度；null 是找不到这个来源系统。 */
    private static final class FixedSettings extends UploadSettingGatewayReader {

        private final String grain;
        private final List<String> asked = new ArrayList<>();

        FixedSettings(String grain) {
            super(null);
            this.grain = grain;
        }

        @Override
        public Optional<Setting> find(long enterpriseId, AccessEnv env, String sourceSystem) {
            asked.add(enterpriseId + " " + env + " " + sourceSystem);
            return grain == null ? Optional.empty() : Optional.of(new Setting(sourceSystem, grain,
                    LocalDate.of(2026, 9, 21), null, new PriceUpload(false, null, null)));
        }
    }

    private static final EffectiveRule NONE = new EffectiveRule("SALES", null, null, List.of(), List.of());

    private static RuleController controller(FixedRules rules, FixedSettings settings) {
        return new RuleController(rules, settings);
    }

    @Test
    void 不传参数_查的是销售规则现在的样子_企业和来源系统取自验签通过的应用() {
        FixedRules rules = new FixedRules(NONE);
        FixedSettings settings = new FixedSettings("LINE");

        OpenRuleEffective data = controller(rules, settings).effective(CALLER, null, null).data();

        assertThat(rules.asked).containsExactly("9657900 SALES false null");
        assertThat(settings.asked).containsExactly("9657900 PROD SRC-HQ");
        assertThat(data.version()).as("没有规则时版本号是 null，不是 v0").isNull();
        assertThat(data.effectiveFrom()).isNull();
        assertThat(data.dataType()).isEqualTo("SALES");
        assertThat(data.include()).isEmpty();
        assertThat(data.exclude()).isEmpty();
    }

    @Test
    void 来源系统今天是日汇总_问销售规则时带上_库存规则不用问粒度() {
        FixedRules rules = new FixedRules(NONE);
        FixedSettings settings = new FixedSettings("DAILY_SUMMARY");

        controller(rules, settings).effective(CALLER, "SALES", null);
        controller(rules, settings).effective(CALLER, "INVENTORY", null);

        assertThat(rules.asked).containsExactly("9657900 SALES true null", "9657900 INVENTORY false null");
        assertThat(settings.asked).as("库存规则里没有只能在 ERP 端执行的条件，不去读粒度").hasSize(1);
    }

    @Test
    void 验签以后来源系统恰好找不到了_按行级答_不报错() {
        FixedRules rules = new FixedRules(NONE);

        controller(rules, new FixedSettings(null)).effective(CALLER, "SALES", null);

        assertThat(rules.asked).containsExactly("9657900 SALES false null");
    }

    @Test
    void 版本号写成v加数字_生效时间带东八区_条件原样带出去_没有名称的条件没有labels() {
        EffectiveRule rule = new EffectiveRule("SALES", 7, LocalDateTime.of(2026, 11, 10, 0, 0),
                List.of(new Condition("category", "IN", List.of("CONSTRUCTION_STEEL"), List.of("建筑钢材"), false),
                        new Condition("bizDate", "GTE", List.of("2025-10-01"), List.of(), false)),
                List.of(new Condition("lineWeight", "GT", List.of("500"), List.of(), true)));

        OpenRuleEffective data = controller(new FixedRules(rule), new FixedSettings("DAILY_SUMMARY"))
                .effective(CALLER, "SALES", null).data();

        assertThat(data.version()).isEqualTo("v7");
        assertThat(data.effectiveFrom()).hasToString("2026-11-10T00:00+08:00");
        assertThat(data.include()).hasSize(2);
        assertThat(data.include().get(0).dim()).isEqualTo("category");
        assertThat(data.include().get(0).op()).isEqualTo("IN");
        assertThat(data.include().get(0).values()).containsExactly("CONSTRUCTION_STEEL");
        assertThat(data.include().get(0).labels()).containsExactly("建筑钢材");
        assertThat(data.include().get(0).erpOnly()).isFalse();
        assertThat(data.include().get(1).labels()).isNull();
        assertThat(data.exclude()).hasSize(1);
        assertThat(data.exclude().get(0).dim()).isEqualTo("lineWeight");
        assertThat(data.exclude().get(0).values()).containsExactly("500");
        assertThat(data.exclude().get(0).erpOnly()).isTrue();
    }

    @Test
    void at的三种写法_带时区的换成东八区的同一刻_不带时区的按东八区_加号成了空格的认回来() {
        FixedRules rules = new FixedRules(NONE);
        RuleController controller = controller(rules, new FixedSettings("LINE"));

        controller.effective(CALLER, "INVENTORY", "2026-11-10T00:00:00+08:00");
        controller.effective(CALLER, "INVENTORY", "2026-11-09T16:00:00Z");
        controller.effective(CALLER, "INVENTORY", "2026-11-10T00:00:00");
        controller.effective(CALLER, "INVENTORY", "2026-11-10T00:00:00 08:00");
        controller.effective(CALLER, "INVENTORY", " 2026-11-10T00:00:00.5 ");

        assertThat(rules.asked).containsExactly("9657900 INVENTORY false 2026-11-10T00:00",
                "9657900 INVENTORY false 2026-11-10T00:00", "9657900 INVENTORY false 2026-11-10T00:00",
                "9657900 INVENTORY false 2026-11-10T00:00", "9657900 INVENTORY false 2026-11-10T00:00:00.500");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "2026-11-10", "昨天", "2026-13-01T00:00:00", "1999-12-31T23:59:59+08:00",
        "3000-01-01T00:00:00", "+999999999-12-31T23:59:59Z", "-999999999-01-01T00:00:00+18:00", "2026-11-10T00:00:00+08:00[Asia/Shanghai]"})
    void at写得不对_是2003_不去查库(String at) {
        FixedRules rules = new FixedRules(NONE);

        assertThatThrownBy(() -> controller(rules, new FixedSettings("LINE")).effective(CALLER, "SALES", at))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
                    assertThat(e.getMessage()).endsWith("：at");
                });
        assertThat(rules.asked).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "sales", "PRICE", "SALES,INVENTORY"})
    void dataType不是那两个_是2003_不去查库(String dataType) {
        FixedRules rules = new FixedRules(NONE);
        FixedSettings settings = new FixedSettings("LINE");

        assertThatThrownBy(() -> controller(rules, settings).effective(CALLER, dataType, null))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
                    assertThat(e.getMessage()).endsWith("：dataType");
                });
        assertThat(rules.asked).isEmpty();
        assertThat(settings.asked).isEmpty();
    }
}
