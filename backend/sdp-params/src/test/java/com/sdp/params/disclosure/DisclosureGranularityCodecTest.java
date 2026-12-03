package com.sdp.params.disclosure;

import static com.sdp.params.disclosure.DisclosureTestKit.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.sdp.common.error.BizException;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 披露粒度取值的合法范围：品名以下可组合的地区只能是全国；整周期可以不单独设，单独设只能旬、月、季、年；层级之间的约束。 */
class DisclosureGranularityCodecTest {

    private static final String FOUR = "{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
            + "\"subProductRegion\":\"NATIONAL\"";

    private static BizException rejected(String text) {
        BizException error = catchThrowableOfType(BizException.class, () -> DisclosureGranularityCodec.parse(text));
        assertThat(error).as("应当被拒绝：" + text).isNotNull();
        return error;
    }

    @Test
    void 合法的写法读得出来_写回去一字不差() {
        String text = json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");

        DisclosureGranularity value = DisclosureGranularityCodec.parse(text);

        assertThat(value).isEqualTo(new DisclosureGranularity(DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.SPEC_BAND, DisclosureSubProductRegion.NATIONAL, DisclosureWholePeriod.MONTH));
        assertThat(DisclosureGranularityCodec.canonical(value)).isEqualTo(text)
                .isEqualTo(FOUR + ",\"wholePeriod\":\"MONTH\"}");
    }

    @Test
    void 项的先后和空白不影响_存进去的写法是固定的() {
        String shuffled = "{ \"wholePeriod\" : \"TEN_DAY\",\n \"specLevel\":\"MATERIAL\", \"finestTime\":\"WEEK\","
                + " \"subProductRegion\":\"NATIONAL\", \"finestRegion\":\"PROVINCE\" }";

        assertThat(DisclosureGranularityCodec.canonical(DisclosureGranularityCodec.parse(shuffled)))
                .isEqualTo(json("PROVINCE", "WEEK", "MATERIAL", "NATIONAL", "TEN_DAY"));
    }

    // ---------------------------------------------------------------- 整周期：可以不单独设

    @Test
    void 整周期不单独设_不写这一项和写null都认_存进去写成null() {
        DisclosureGranularity absent = DisclosureGranularityCodec.parse(FOUR + "}");
        DisclosureGranularity explicit = DisclosureGranularityCodec.parse(FOUR + ",\"wholePeriod\":null}");

        assertThat(absent).isEqualTo(explicit);
        assertThat(absent.wholePeriod()).isNull();
        assertThat(absent.wholePeriodSet()).isFalse();
        assertThat(DisclosureGranularityCodec.canonical(absent)).isEqualTo(FOUR + ",\"wholePeriod\":null}")
                .isEqualTo(json("CITY", "DAY", "SPEC_BAND", "NATIONAL", null));
        // 写回去再读还是它
        assertThat(DisclosureGranularityCodec.parse(DisclosureGranularityCodec.canonical(absent))).isEqualTo(absent);
        assertThat(DisclosureGranularityCodec.parseStored(DisclosureGranularityCodec.canonical(absent)))
                .isEqualTo(absent);
    }

    @Test
    void 整周期不单独设时_品名一级到月也收_实际执行的由读取入口抬到月() {
        DisclosureGranularity value = DisclosureGranularityCodec.parse(
                json("CITY", "MONTH", "SPEC_BAND", "NATIONAL", null));

        assertThat(value.wholePeriodTooFine()).isFalse();
        assertThat(value.executedWholePeriod(DisclosureWholePeriod.TEN_DAY)).isEqualTo(DisclosureWholePeriod.MONTH);
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEN_DAY", "MONTH", "QUARTER", "YEAR"})
    void 整周期单独设可以是旬月季年(String wholePeriod) {
        assertThat(DisclosureGranularityCodec.parse(json("CITY", "DAY", "SPEC_BAND", "NATIONAL", wholePeriod))
                .wholePeriod().name()).isEqualTo(wholePeriod);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DAY", "WEEK", "DAY_T1", "HOUR", "HALF_YEAR", "day", "month", "月", "", "null", "NONE",
            "DEFAULT"})
    void 整周期不能配到日_不提供周_别的写法也不认(String wholePeriod) {
        BizException error = rejected(json("CITY", "DAY", "SPEC_BAND", "NATIONAL", wholePeriod));

        assertThat(error.errorCode()).isEqualTo(DisclosureParamErrorCode.WHOLE_PERIOD_INVALID);
        assertThat(error.getMessage()).contains("旬、月、季、年").contains("不能配到日").contains("不提供周");
    }

    // ---------------------------------------------------------------- 品名以下可组合的地区：只能是全国

    @ParameterizedTest
    @ValueSource(strings = {"PROVINCE", "CITY"})
    void 品名以下可组合的地区是省或地级市的_新提交的不认_错误码3980(String region) {
        for (String wholePeriod : new String[] {"TEN_DAY", "MONTH", "YEAR", null}) {
            BizException error = rejected(json("CITY", "DAY", "SPEC_BAND", region, wholePeriod));

            assertThat(error.errorCode()).isEqualTo(DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
            assertThat(error.errorCode().code()).isEqualTo(3980);
            assertThat(error.getMessage()).contains("只能选全国");
        }
        // 品名一级本来就到省、规格层级只到品名的也一样：不看别的项
        assertThat(rejected(json("PROVINCE", "MONTH", "PRODUCT", region, "YEAR")).errorCode())
                .isEqualTo(DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROVINCE", "CITY"})
    void 品名以下可组合的地区是省或地级市的_已经存下的内容读得出来(String region) {
        String stored = json("CITY", "DAY", "SPEC_BAND", region, "MONTH");

        DisclosureGranularity value = DisclosureGranularityCodec.parseStored(stored);

        assertThat(value.subProductRegion().name()).isEqualTo(region);
        assertThat(value.subProductRegion().selectable()).isFalse();
        assertThat(DisclosureGranularityCodec.canonical(value)).isEqualTo(stored);
        // 读出来也不会被执行：实际执行的地区是全国
        assertThat(value.cappedBy(DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY)
                .subProductRegion()).isEqualTo(DisclosureSubProductRegion.NATIONAL);
    }

    @Test
    void 已经存下的内容_写法不对的照样不认() {
        for (String text : new String[] {"不是 JSON", "{}", json("CITY", "DAY", "SPEC_BAND", "DISTRICT", "MONTH"),
                json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "DAY")}) {
            BizException error = catchThrowableOfType(BizException.class,
                    () -> DisclosureGranularityCodec.parseStored(text));
            assertThat(error).as(text).isNotNull();
        }
    }

    // ---------------------------------------------------------------- 写法

    @Test
    void 每一项的取值都要在选项里() {
        assertThat(rejected(json("COUNTY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected(json("NATIONAL", "DAY", "SPEC_BAND", "NATIONAL", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected(json("CITY", "HOUR", "SPEC_BAND", "NATIONAL", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        // 品名一级的时间粒度没有季、年
        assertThat(rejected(json("CITY", "QUARTER", "SPEC_BAND", "NATIONAL", "YEAR")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        // 大类一级不开放到单一规格
        assertThat(rejected(json("CITY", "DAY", "SINGLE_SPEC", "NATIONAL", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        // 品名以下可组合的地区：销售大区、区县这些写法不在选项里
        for (String region : new String[] {"DISTRICT", "SALES_REGION", "REGION", "national", "全国", ""}) {
            assertThat(rejected(json("CITY", "DAY", "SPEC_BAND", region, "MONTH")).errorCode()).as(region)
                    .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        }
        assertThat(rejected(json("city", "DAY", "SPEC_BAND", "NATIONAL", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
    }

    @Test
    void 前四项缺一不可_不能是空值_不能不是字符串() {
        assertThat(rejected("{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                + "\"wholePeriod\":\"MONTH\"}").getMessage()).contains("品名以下可组合的地区");
        assertThat(rejected("{\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\",\"subProductRegion\":\"NATIONAL\","
                + "\"wholePeriod\":\"MONTH\"}").errorCode()).isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected("{\"finestRegion\":null,\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                + "\"subProductRegion\":\"NATIONAL\",\"wholePeriod\":\"MONTH\"}").errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected("{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                + "\"subProductRegion\":null,\"wholePeriod\":\"MONTH\"}").errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected("{\"finestRegion\":1,\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                + "\"subProductRegion\":\"NATIONAL\",\"wholePeriod\":\"MONTH\"}").errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        // 整周期写了就得是字符串
        assertThat(rejected(FOUR + ",\"wholePeriod\":30}").errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected(FOUR + ",\"wholePeriod\":false}").errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected(FOUR + ",\"wholePeriod\":{}}").errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "null", "[]", "\"MONTH\"", "12", "{", "not json",
            "{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                    + "\"subProductRegion\":\"NATIONAL\",\"wholePeriod\":\"MONTH\"} trailing",
            "{\"finestRegion\":\"CITY\",\"finestRegion\":\"PROVINCE\",\"finestTime\":\"DAY\","
                    + "\"specLevel\":\"SPEC_BAND\",\"subProductRegion\":\"NATIONAL\",\"wholePeriod\":\"MONTH\"}",
            "{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                    + "\"subProductRegion\":\"NATIONAL\",\"subProductRegion\":\"PROVINCE\",\"wholePeriod\":\"MONTH\"}",
            "{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                    + "\"subProductRegion\":\"NATIONAL\",\"wholePeriod\":\"MONTH\",\"k\":\"1\"}",
            "{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                    + "\"subProductRegion\":\"NATIONAL\",\"wholePeriod\":null,\"allowSubProductRegion\":\"PROVINCE\"}"})
    void 不是约定的写法的不认_多出来的项_重复的项_后面跟着别的东西都不行(String text) {
        assertThat(rejected(text).errorCode()).isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
    }

    @Test
    void 提示里不带提交上来的原文() {
        BizException error = rejected(json("CITY<script>", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));

        assertThat(error.getMessage()).doesNotContain("script").doesNotContain("CITY");
    }

    @Test
    void 层级之间的约束_单独设的整周期不能比品名一级的时间粒度更细() {
        BizException error = rejected(json("CITY", "MONTH", "SPEC_BAND", "NATIONAL", "TEN_DAY"));

        assertThat(error.errorCode()).isEqualTo(DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE);
        assertThat(error.getMessage()).contains("整周期");
        // 品名一级到日、周、旬时整周期可以是旬；到月时至少是月
        for (String time : new String[] {"DAY", "WEEK", "TEN_DAY"}) {
            assertThat(DisclosureGranularityCodec.parse(json("CITY", time, "SPEC_BAND", "NATIONAL", "TEN_DAY")))
                    .isNotNull();
        }
        assertThat(DisclosureGranularityCodec.parse(json("CITY", "MONTH", "SPEC_BAND", "NATIONAL", "MONTH")))
                .isNotNull();
        assertThat(DisclosureGranularityCodec.parse(json("CITY", "MONTH", "SPEC_BAND", "NATIONAL", "YEAR")))
                .isNotNull();
    }

    @Test
    void 规格层级只到品名的大类_品名以下的两项照样要合规() {
        // 只到品名时品名以下的两项暂时用不上，但仍然是配置的一部分：以后放开规格层级时它们马上起作用，所以一样要合规
        assertThat(DisclosureGranularityCodec.parse(json("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", "MONTH"))
                .specLevel()).isEqualTo(DisclosureSpecLevel.PRODUCT);
        assertThat(rejected(json("PROVINCE", "TEN_DAY", "PRODUCT", "PROVINCE", "MONTH")).errorCode())
                .isEqualTo(DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
        assertThat(rejected(json("PROVINCE", "MONTH", "PRODUCT", "NATIONAL", "TEN_DAY")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE);
    }
}
