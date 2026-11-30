package com.sdp.enterprise.listing;

import com.sdp.common.auth.Feature;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.SingleObjectChangeType;
import java.util.Optional;

/**
 * 规模档（非钢材）的分界值：一组一起变的规则，按规则型变更登记（PRD 08 第 7.7 节，N-83；PG-O05 的“非钢材规模档”页签）。
 * 登记成组件以后，提交、复核、到时间生效、历史版本、审计都由参数中心给出，这里只管内容对不对。
 *
 * <p>权限挂在权限矩阵的“非钢材下游准入与申报核对”一行上；调整须复核（默认）。
 * 调整以后已经申报的企业按新分界值重新归档，落不进任何一档的提示企业重新选择（{@link NonSteelScaleBands#resolve}）。
 */
public final class NonSteelScaleBandChangeType extends SingleObjectChangeType {

    public static final String CODE = "NS_SCALE_BAND";

    public NonSteelScaleBandChangeType() {
        super(CODE, "规模档（非钢材）分界值", "NSB", ChangeAccess.of(Feature.OP_NS_DOWNSTREAM));
    }

    @Override
    protected String normalize(String rawValue) {
        return NonSteelScaleBands.parse(rawValue).canonical();
    }

    @Override
    public String describe(String objectKey, String value) {
        return NonSteelScaleBands.parse(value).describe();
    }

    @Override
    public Optional<String> defaultValue(String objectKey) {
        return Optional.of(NonSteelScaleBands.DEFAULT.canonical());
    }
}
