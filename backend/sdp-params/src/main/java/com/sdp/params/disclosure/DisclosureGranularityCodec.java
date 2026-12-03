package com.sdp.params.disclosure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sdp.common.error.BizException;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import java.util.Iterator;
import java.util.List;

/**
 * 披露粒度在变更单里的写法：一个 JSON 对象，前四项必有，取值是选项的编码，例如
 * <pre>
 * {"finestRegion":"CITY","finestTime":"DAY","specLevel":"SPEC_BAND","subProductRegion":"NATIONAL","wholePeriod":"MONTH"}
 * </pre>
 * {@code wholePeriod} 是这个大类单独设的整周期；不单独设（跟全平台默认值）的写 {@code null}，不写这一项也一样。
 *
 * <p>这里只查内容本身对不对（和哪个大类、现在的标准化深度、全平台参数都无关的那部分）：
 * 前四项齐全、没有多余的项、取值在选项里；品名以下可组合的地区只能是全国；单独设的整周期只能是旬、月、季、年，
 * 并且不比品名一级的最细时间粒度细。单独设的整周期和全平台默认值的比较在 {@link DisclosureGranularityChangeType#check}。
 *
 * <p>两个读法：{@link #parse} 给新提交的内容用，带上面全部检查；{@link #parseStored} 给已经存下的内容用
 * （变更单上原来的内容、以前生效的版本），那些内容是按当时的规则查过的，里面可能有省、地级市，只读不拦。
 */
public final class DisclosureGranularityCodec {

    static final String FINEST_REGION = "finestRegion";
    static final String FINEST_TIME = "finestTime";
    static final String SPEC_LEVEL = "specLevel";
    static final String SUB_PRODUCT_REGION = "subProductRegion";
    static final String WHOLE_PERIOD = "wholePeriod";

    private static final List<String> FIELDS = List.of(FINEST_REGION, FINEST_TIME, SPEC_LEVEL, SUB_PRODUCT_REGION,
            WHOLE_PERIOD);
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private DisclosureGranularityCodec() {
    }

    /**
     * 读新提交的内容并检查。
     *
     * @throws BizException 写法不对（2820）、整周期不是旬月季年（2821）、单独设的整周期比品名一级细（2822）、
     *                      品名以下可组合的地区不是全国（3980）
     */
    public static DisclosureGranularity parse(String text) {
        DisclosureGranularity granularity = read(text);
        if (!granularity.subProductRegion().selectable()) {
            throw new BizException(DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL);
        }
        if (granularity.wholePeriodTooFine()) {
            throw new BizException(DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE,
                    "单独设的整周期不能比品名一级的最细时间粒度更细");
        }
        return granularity;
    }

    /**
     * 读已经存下的内容：变更单上“原来的内容”、已经复核通过等着生效的内容、以前生效的版本。
     * 写法照样查（2820、2821），但不拦“品名以下可组合的地区是省、地级市”：2026-12 以前的内容里有，要读得出来。
     * 读出来的省、地级市不会被执行：实际执行的地区由 {@link DisclosureGranularity#cappedBy} 固定成全国。
     */
    public static DisclosureGranularity parseStored(String text) {
        return read(text);
    }

    private static DisclosureGranularity read(String text) {
        JsonNode root;
        try {
            root = MAPPER.readTree(text);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw invalid("披露粒度的内容不是约定的写法");
        }
        if (root == null || !root.isObject()) {
            throw invalid("披露粒度的内容不是约定的写法");
        }
        for (Iterator<String> names = root.fieldNames(); names.hasNext();) {
            if (!FIELDS.contains(names.next())) {
                throw invalid("披露粒度的内容里有不认识的项");
            }
        }
        DisclosureRegionGrain finestRegion = choice(root, FINEST_REGION, "最细地区粒度", DisclosureRegionGrain.class);
        DisclosureTimeGrain finestTime = choice(root, FINEST_TIME, "最细时间粒度", DisclosureTimeGrain.class);
        DisclosureSpecLevel specLevel = choice(root, SPEC_LEVEL, "规格层级", DisclosureSpecLevel.class);
        DisclosureSubProductRegion subProductRegion = choice(root, SUB_PRODUCT_REGION, "品名以下可组合的地区",
                DisclosureSubProductRegion.class);
        return new DisclosureGranularity(finestRegion, finestTime, specLevel, subProductRegion, wholePeriod(root));
    }

    /**
     * 存进库里的写法：五项按固定的顺序，没有空白；不单独设整周期的写 null。同样的配置写出来一字不差。
     */
    public static String canonical(DisclosureGranularity granularity) {
        return "{\"" + FINEST_REGION + "\":\"" + granularity.finestRegion().name() + "\",\"" + FINEST_TIME + "\":\""
                + granularity.finestTime().name() + "\",\"" + SPEC_LEVEL + "\":\"" + granularity.specLevel().name()
                + "\",\"" + SUB_PRODUCT_REGION + "\":\"" + granularity.subProductRegion().name() + "\",\""
                + WHOLE_PERIOD + "\":"
                + (granularity.wholePeriod() == null ? "null" : "\"" + granularity.wholePeriod().name() + "\"") + "}";
    }

    /** 没有这一项、或者写的是 null：不单独设。 */
    private static DisclosureWholePeriod wholePeriod(JsonNode root) {
        JsonNode node = root.get(WHOLE_PERIOD);
        if (node == null || node.isNull()) {
            return null;
        }
        String text = text(root, WHOLE_PERIOD, "品名以下查询的整周期");
        for (DisclosureWholePeriod period : DisclosureWholePeriod.values()) {
            if (period.name().equals(text)) {
                return period;
            }
        }
        // 日、周这些写法单独报：这是 PV-133 明写不允许的，提示里说清楚
        throw new BizException(DisclosureParamErrorCode.WHOLE_PERIOD_INVALID);
    }

    private static <E extends Enum<E>> E choice(JsonNode root, String field, String name, Class<E> type) {
        String text = text(root, field, name);
        for (E option : type.getEnumConstants()) {
            if (option.name().equals(text)) {
                return option;
            }
        }
        throw invalid(name + "的取值不在可选的范围内");
    }

    private static String text(JsonNode root, String field, String name) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            throw invalid("请选择" + name);
        }
        if (!node.isTextual()) {
            throw invalid(name + "的取值不在可选的范围内");
        }
        return node.textValue();
    }

    private static BizException invalid(String message) {
        return new BizException(DisclosureParamErrorCode.GRANULARITY_INVALID, message);
    }
}
