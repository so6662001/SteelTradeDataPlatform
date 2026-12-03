package com.sdp.params.disclosure;

import com.sdp.common.error.BizException;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;

/**
 * 全平台的最细地区粒度、最细时间粒度、品名以下查询的整周期的默认值
 * （平台参数 disclosure.finestRegion、disclosure.finestTime、disclosure.wholePeriod）换成披露粒度的写法。
 * 读到的选项这里不认识时按读不到处理（5820），不猜一个值。
 */
final class DisclosureGlobalGrains {

    private DisclosureGlobalGrains() {
    }

    static DisclosureRegionGrain region(ParamSnapshot params) {
        String choice = params.choice(PlatformParams.DISCLOSURE_FINEST_REGION);
        for (DisclosureRegionGrain grain : DisclosureRegionGrain.values()) {
            if (grain.name().equals(choice)) {
                return grain;
            }
        }
        throw new BizException(DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE);
    }

    /** “日，T+1”“日，T+3”说的是日粒度的数据晚几天出，粒度都是日。 */
    static DisclosureTimeGrain time(ParamSnapshot params) {
        String choice = params.choice(PlatformParams.DISCLOSURE_FINEST_TIME);
        if ("DAY_T1".equals(choice) || "DAY_T3".equals(choice)) {
            return DisclosureTimeGrain.DAY;
        }
        for (DisclosureTimeGrain grain : DisclosureTimeGrain.values()) {
            if (grain.name().equals(choice)) {
                return grain;
            }
        }
        throw new BizException(DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE);
    }

    /** “品名以下查询的整周期”的全平台默认值。 */
    static DisclosureWholePeriod wholePeriod(ParamSnapshot params) {
        String choice = params.choice(PlatformParams.DISCLOSURE_WHOLE_PERIOD);
        for (DisclosureWholePeriod period : DisclosureWholePeriod.values()) {
            if (period.name().equals(choice)) {
                return period;
            }
        }
        throw new BizException(DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE);
    }
}
