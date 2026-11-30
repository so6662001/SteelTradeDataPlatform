package com.sdp.enterprise.ops;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.params.EffectiveParam;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 限流配额的取值规则：默认值从参数中心来，运营定了的用定的，没定的跟随默认值；能填的范围。不连数据库。
 */
class IngestQuotaTest {

    private static final long ENTERPRISE = 9_560_002L;
    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 30, 10, 0);
    private static final IngestQuotaDefaults DEFAULTS = new IngestQuotaDefaults(1200, 1000);

    private static ParamSnapshot params(String ratePerSecond, String batchMaxRows) {
        Map<String, EffectiveParam> values = new HashMap<>();
        put(values, PlatformParams.INGEST_RATE_LIMIT_PER_SECOND, ratePerSecond);
        put(values, PlatformParams.INGEST_BATCH_MAX_ROWS, batchMaxRows);
        return new ParamSnapshot(values, Map.of(), AT);
    }

    private static void put(Map<String, EffectiveParam> values, ParamDefinition definition, String value) {
        values.put(definition.code(), new EffectiveParam(definition, value, 1, AT, false));
    }

    @Test
    void 默认值取自参数中心_每秒的次数乘六十是每分钟的上限() {
        assertThat(IngestQuotaDefaults.from(params("20", "1000"))).isEqualTo(new IngestQuotaDefaults(1200, 1000));
        assertThat(IngestQuotaDefaults.from(params("50", "2000"))).isEqualTo(new IngestQuotaDefaults(3000, 2000));
    }

    @Test
    void 参数登记的默认值是每秒二十次和一千行() {
        // PRD 08 第 7.5 节：限流每秒 20 次，单次批量上限 1000 行
        assertThat(PlatformParams.INGEST_RATE_LIMIT_PER_SECOND.defaultValue()).isEqualTo("20");
        assertThat(PlatformParams.INGEST_BATCH_MAX_ROWS.defaultValue()).isEqualTo("1000");
    }

    @Test
    void 没有调整过的企业_两项都跟随默认值_版本号是零() {
        IngestQuota quota = IngestQuota.of(ENTERPRISE, null, DEFAULTS);

        assertThat(quota.ratePerMinute()).isEqualTo(1200);
        assertThat(quota.batchMaxRows()).isEqualTo(1000);
        assertThat(quota.rateCustomized()).isFalse();
        assertThat(quota.batchCustomized()).isFalse();
        assertThat(quota.quotaVersion()).isZero();
        assertThat(quota.updatedAt()).isNull();
        assertThat(quota.defaults()).isEqualTo(DEFAULTS);
    }

    @Test
    void 运营只定了一项_另一项跟随默认值_默认值变了它跟着变() {
        IngestQuotaOverride override = new IngestQuotaOverride(ENTERPRISE, 2400, null, 3, AT);

        IngestQuota quota = IngestQuota.of(ENTERPRISE, override, DEFAULTS);
        assertThat(quota.ratePerMinute()).isEqualTo(2400);
        assertThat(quota.rateCustomized()).isTrue();
        assertThat(quota.batchMaxRows()).isEqualTo(1000);
        assertThat(quota.batchCustomized()).isFalse();
        assertThat(quota.quotaVersion()).isEqualTo(3);
        assertThat(quota.updatedAt()).isEqualTo(AT);

        IngestQuota later = IngestQuota.of(ENTERPRISE, override, new IngestQuotaDefaults(600, 2000));
        assertThat(later.ratePerMinute()).as("运营定了的不跟着默认值变").isEqualTo(2400);
        assertThat(later.batchMaxRows()).as("跟随默认值的跟着变").isEqualTo(2000);
    }

    @Test
    void 能填的范围_照原型的输入框_两头都算在内() {
        assertThat(IngestQuotaLimits.rateAllowed(59)).isFalse();
        assertThat(IngestQuotaLimits.rateAllowed(60)).isTrue();
        assertThat(IngestQuotaLimits.rateAllowed(6000)).isTrue();
        assertThat(IngestQuotaLimits.rateAllowed(6001)).isFalse();
        assertThat(IngestQuotaLimits.batchAllowed(499)).isFalse();
        assertThat(IngestQuotaLimits.batchAllowed(500)).isTrue();
        assertThat(IngestQuotaLimits.batchAllowed(5000)).isTrue();
        assertThat(IngestQuotaLimits.batchAllowed(5001)).isFalse();
    }

    @Test
    void 登记的默认值在能填的范围里() {
        IngestQuotaDefaults defaults = IngestQuotaDefaults.from(params(
                PlatformParams.INGEST_RATE_LIMIT_PER_SECOND.defaultValue(),
                PlatformParams.INGEST_BATCH_MAX_ROWS.defaultValue()));

        assertThat(IngestQuotaLimits.rateAllowed(defaults.ratePerMinute())).isTrue();
        assertThat(IngestQuotaLimits.batchAllowed(defaults.batchMaxRows())).isTrue();
    }
}
