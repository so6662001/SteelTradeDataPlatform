package com.sdp.params.disclosure;

import static com.sdp.params.disclosure.DisclosureTestKit.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.sdp.common.error.BizException;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 披露粒度取值的合法范围：整周期只能旬、月、季、年；层级之间的约束。 */
class DisclosureGranularityCodecTest {

    private static BizException rejected(String text) {
        BizException error = catchThrowableOfType(BizException.class, () -> DisclosureGranularityCodec.parse(text));
        assertThat(error).as("应当被拒绝：" + text).isNotNull();
        return error;
    }

    @Test
    void 合法的写法读得出来_写回去一字不差() {
        String text = json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH");

        DisclosureGranularity value = DisclosureGranularityCodec.parse(text);

        assertThat(value).isEqualTo(new DisclosureGranularity(DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.SPEC_BAND, DisclosureRegionGrain.PROVINCE, DisclosureWholePeriod.MONTH));
        assertThat(DisclosureGranularityCodec.canonical(value)).isEqualTo(text);
    }

    @Test
    void 项的先后和空白不影响_存进去的写法是固定的() {
        String shuffled = "{ \"wholePeriod\" : \"TEN_DAY\",\n \"specLevel\":\"MATERIAL\", \"finestTime\":\"WEEK\","
                + " \"subProductRegion\":\"PROVINCE\", \"finestRegion\":\"PROVINCE\" }";

        assertThat(DisclosureGranularityCodec.canonical(DisclosureGranularityCodec.parse(shuffled)))
                .isEqualTo(json("PROVINCE", "WEEK", "MATERIAL", "PROVINCE", "TEN_DAY"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEN_DAY", "MONTH", "QUARTER", "YEAR"})
    void 整周期可以是旬月季年(String wholePeriod) {
        assertThat(DisclosureGranularityCodec.parse(json("CITY", "DAY", "SPEC_BAND", "PROVINCE", wholePeriod))
                .wholePeriod().name()).isEqualTo(wholePeriod);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DAY", "WEEK", "DAY_T1", "HOUR", "HALF_YEAR", "day", "month", "月", ""})
    void 整周期不能配到日_不提供周_别的写法也不认(String wholePeriod) {
        BizException error = rejected(json("CITY", "DAY", "SPEC_BAND", "PROVINCE", wholePeriod));

        assertThat(error.errorCode()).isEqualTo(DisclosureParamErrorCode.WHOLE_PERIOD_INVALID);
        assertThat(error.getMessage()).contains("旬、月、季、年").contains("不能配到日").contains("不提供周");
    }

    @Test
    void 每一项的取值都要在选项里() {
        assertThat(rejected(json("COUNTY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected(json("CITY", "HOUR", "SPEC_BAND", "PROVINCE", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        // 品名一级的时间粒度没有季、年
        assertThat(rejected(json("CITY", "QUARTER", "SPEC_BAND", "PROVINCE", "YEAR")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        // 大类一级不开放到单一规格
        assertThat(rejected(json("CITY", "DAY", "SINGLE_SPEC", "PROVINCE", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected(json("CITY", "DAY", "SPEC_BAND", "DISTRICT", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected(json("city", "DAY", "SPEC_BAND", "PROVINCE", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
    }

    @Test
    void 五项缺一不可_不能是空值_不能不是字符串() {
        assertThat(rejected("{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                + "\"subProductRegion\":\"PROVINCE\"}").getMessage()).contains("整周期");
        assertThat(rejected("{\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\",\"subProductRegion\":\"PROVINCE\","
                + "\"wholePeriod\":\"MONTH\"}").errorCode()).isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected("{\"finestRegion\":null,\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                + "\"subProductRegion\":\"PROVINCE\",\"wholePeriod\":\"MONTH\"}").errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected("{\"finestRegion\":1,\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                + "\"subProductRegion\":\"PROVINCE\",\"wholePeriod\":\"MONTH\"}").errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
        assertThat(rejected("{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                + "\"subProductRegion\":\"PROVINCE\",\"wholePeriod\":30}").errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "null", "[]", "\"MONTH\"", "12", "{", "not json",
            "{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                    + "\"subProductRegion\":\"PROVINCE\",\"wholePeriod\":\"MONTH\"} trailing",
            "{\"finestRegion\":\"CITY\",\"finestRegion\":\"PROVINCE\",\"finestTime\":\"DAY\","
                    + "\"specLevel\":\"SPEC_BAND\",\"subProductRegion\":\"PROVINCE\",\"wholePeriod\":\"MONTH\"}",
            "{\"finestRegion\":\"CITY\",\"finestTime\":\"DAY\",\"specLevel\":\"SPEC_BAND\","
                    + "\"subProductRegion\":\"PROVINCE\",\"wholePeriod\":\"MONTH\",\"k\":\"1\"}"})
    void 不是约定的写法的不认_多出来的项_重复的项_后面跟着别的东西都不行(String text) {
        assertThat(rejected(text).errorCode()).isEqualTo(DisclosureParamErrorCode.GRANULARITY_INVALID);
    }

    @Test
    void 提示里不带提交上来的原文() {
        BizException error = rejected(json("CITY<script>", "DAY", "SPEC_BAND", "PROVINCE", "MONTH"));

        assertThat(error.getMessage()).doesNotContain("script").doesNotContain("CITY");
    }

    @Test
    void 层级之间的约束_品名以下可组合的地区不能比品名一级的更细() {
        BizException error = rejected(json("PROVINCE", "DAY", "SPEC_BAND", "CITY", "MONTH"));

        assertThat(error.errorCode()).isEqualTo(DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE);
        assertThat(error.getMessage()).contains("地区");
        // 一样粗、更粗都可以
        assertThat(DisclosureGranularityCodec.parse(json("CITY", "DAY", "SPEC_BAND", "CITY", "MONTH"))).isNotNull();
        assertThat(DisclosureGranularityCodec.parse(json("CITY", "DAY", "SPEC_BAND", "PROVINCE", "MONTH")))
                .isNotNull();
        assertThat(DisclosureGranularityCodec.parse(json("PROVINCE", "DAY", "SPEC_BAND", "PROVINCE", "MONTH")))
                .isNotNull();
    }

    @Test
    void 层级之间的约束_整周期不能比品名一级的时间粒度更细() {
        BizException error = rejected(json("CITY", "MONTH", "SPEC_BAND", "PROVINCE", "TEN_DAY"));

        assertThat(error.errorCode()).isEqualTo(DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE);
        assertThat(error.getMessage()).contains("整周期");
        // 品名一级到日、周、旬时整周期可以是旬；到月时至少是月
        for (String time : new String[] {"DAY", "WEEK", "TEN_DAY"}) {
            assertThat(DisclosureGranularityCodec.parse(json("CITY", time, "SPEC_BAND", "PROVINCE", "TEN_DAY")))
                    .isNotNull();
        }
        assertThat(DisclosureGranularityCodec.parse(json("CITY", "MONTH", "SPEC_BAND", "PROVINCE", "MONTH")))
                .isNotNull();
        assertThat(DisclosureGranularityCodec.parse(json("CITY", "MONTH", "SPEC_BAND", "PROVINCE", "YEAR")))
                .isNotNull();
    }

    @Test
    void 规格层级只到品名的大类_品名以下的两项照样要填而且合规() {
        // 只到品名时品名以下的两项暂时用不上，但仍然是配置的一部分：以后放开规格层级时它们马上起作用，所以一样要合规
        assertThat(DisclosureGranularityCodec.parse(json("PROVINCE", "TEN_DAY", "PRODUCT", "PROVINCE", "MONTH"))
                .specLevel()).isEqualTo(DisclosureSpecLevel.PRODUCT);
        assertThat(rejected(json("PROVINCE", "TEN_DAY", "PRODUCT", "CITY", "MONTH")).errorCode())
                .isEqualTo(DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE);
    }
}
