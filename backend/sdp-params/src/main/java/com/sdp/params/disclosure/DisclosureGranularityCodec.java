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
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import java.util.Iterator;
import java.util.List;

/**
 * 披露粒度在变更单里的写法：一个 JSON 对象，正好五项，取值是选项的编码，例如
 * <pre>
 * {"finestRegion":"CITY","finestTime":"DAY","specLevel":"SPEC_BAND","subProductRegion":"PROVINCE","wholePeriod":"MONTH"}
 * </pre>
 * 这里只查内容本身对不对（和哪个大类、现在的标准化深度、全平台参数都无关的那部分）：
 * 五项齐全、没有多余的项、取值在选项里；整周期只能是旬、月、季、年；品名以下的地区、时间不比品名一级的细。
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
     * 读出来并检查。
     *
     * @throws BizException 写法不对（2820）、整周期不是旬月季年（2821）、品名以下比品名一级细（2822）
     */
    public static DisclosureGranularity parse(String text) {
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
        DisclosureRegionGrain subProductRegion = choice(root, SUB_PRODUCT_REGION, "品名以下可组合的最细地区",
                DisclosureRegionGrain.class);
        DisclosureWholePeriod wholePeriod = wholePeriod(root);
        DisclosureGranularity granularity = new DisclosureGranularity(finestRegion, finestTime, specLevel,
                subProductRegion, wholePeriod);
        if (granularity.subProductRegionTooFine()) {
            throw new BizException(DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE,
                    "品名以下可组合的最细地区不能比品名一级的最细地区更细");
        }
        if (granularity.wholePeriodTooFine()) {
            throw new BizException(DisclosureParamErrorCode.SUB_PRODUCT_TOO_FINE,
                    "品名以下查询的整周期不能比品名一级的最细时间粒度更细");
        }
        return granularity;
    }

    /** 存进库里的写法：五项按固定的顺序，没有空白。同样的配置写出来一字不差。 */
    public static String canonical(DisclosureGranularity granularity) {
        return "{\"" + FINEST_REGION + "\":\"" + granularity.finestRegion().name() + "\",\"" + FINEST_TIME + "\":\""
                + granularity.finestTime().name() + "\",\"" + SPEC_LEVEL + "\":\"" + granularity.specLevel().name()
                + "\",\"" + SUB_PRODUCT_REGION + "\":\"" + granularity.subProductRegion().name() + "\",\""
                + WHOLE_PERIOD + "\":\"" + granularity.wholePeriod().name() + "\"}";
    }

    private static DisclosureWholePeriod wholePeriod(JsonNode root) {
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
