package com.sdp.enterprise.listing;

import com.sdp.common.params.EffectiveParam;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** 测试用的参数读取：上架用到的三个参数，取值由测试给。 */
final class ListingTestParams {

    private ListingTestParams() {
    }

    /** 池变更频率、申报核对的连续月数和占比都由测试给。 */
    static ParamReader reader(String poolFrequency, int checkMonths, int checkSharePercent) {
        Map<String, EffectiveParam> values = new LinkedHashMap<>();
        put(values, PlatformParams.DISCLOSURE_POOL_CHANGE_FREQUENCY, poolFrequency);
        put(values, PlatformParams.OTHER_DECLARATION_CHECK_MONTHS, Integer.toString(checkMonths));
        put(values, PlatformParams.OTHER_DECLARATION_CHECK_SHARE_PERCENT, Integer.toString(checkSharePercent));
        ParamSnapshot snapshot = new ParamSnapshot(values, Map.of(), LocalDateTime.of(2026, 11, 30, 10, 0));
        return new ParamReader() {
            @Override
            public ParamSnapshot snapshot() {
                return snapshot;
            }

            @Override
            public ParamSnapshot fresh() {
                return snapshot;
            }
        };
    }

    /** 都是默认值：每自然月一次，连续 3 个月，占比 10%。 */
    static ParamReader defaults() {
        return reader("MONTHLY", 3, 10);
    }

    private static void put(Map<String, EffectiveParam> values, ParamDefinition definition, String value) {
        values.put(definition.code(), new EffectiveParam(definition, value, 1, null, false));
    }
}
