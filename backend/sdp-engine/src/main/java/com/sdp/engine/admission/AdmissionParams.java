package com.sdp.engine.admission;

import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.disclosure.DisclosureParams;
import com.sdp.disclosure.rollup.RollupParams;

/**
 * 从参数中心的一份快照里填出披露门槛和合并上卷的门槛。这里没有任何默认值：读不到就是读不到（抛 5820），
 * 不拿一个数顶上。
 */
public final class AdmissionParams {

    private AdmissionParams() {
    }

    /** 披露门槛：九个字段和参数中心登记的九个参数一一对应。 */
    public static DisclosureParams disclosure(ParamSnapshot snapshot) {
        return new DisclosureParams(
                snapshot.intValue(PlatformParams.DISCLOSURE_N_MIN),
                snapshot.intValue(PlatformParams.DISCLOSURE_K),
                snapshot.intValue(PlatformParams.DISCLOSURE_DOMINANCE_1),
                snapshot.intValue(PlatformParams.DISCLOSURE_DOMINANCE_2),
                snapshot.choice(PlatformParams.DISCLOSURE_TONNAGE_ROUNDING),
                snapshot.intList(PlatformParams.DISCLOSURE_CONTRIBUTOR_BANDS),
                snapshot.intValue(PlatformParams.PRICE_K),
                snapshot.intValue(PlatformParams.PRICE_DOMINANCE_1),
                snapshot.intValue(PlatformParams.PRICE_DOMINANCE_2));
    }

    /** 合并上卷的门槛：披露门槛加“上卷保留成员数”（需求 21.21，参数 disclosure.rollupMinStandalone）。 */
    public static RollupParams rollup(ParamSnapshot snapshot) {
        return new RollupParams(disclosure(snapshot),
                snapshot.intValue(PlatformParams.DISCLOSURE_ROLLUP_MIN_STANDALONE));
    }
}
