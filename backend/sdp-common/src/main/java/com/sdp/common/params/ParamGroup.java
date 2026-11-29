package com.sdp.common.params;

import com.sdp.common.auth.Feature;

/**
 * 平台参数的分组，对应 PRD 08 第 7 节的各小节。每组带着这一组参数默认的规矩，个别参数可以另外指定。
 *
 * <p>谁能改：按权限矩阵（PRD 01 第 3.4 节）里的功能行。7.1、7.2、7.3 对应的行是明确的；
 * 7.4 至 7.7 PRD 没有写由哪个角色改，取的是矩阵里最接近的一行〔自行决定〕。
 * <p>是否须双人复核：7.1、7.3 是 PRD 明写的，7.2 在 SM-26 的适用对象里；7.4 跟着达标参数走〔自行决定〕；
 * 7.5 PRD 没有要求复核。
 */
public enum ParamGroup {

    DISCLOSURE("披露参数", "7.1", Feature.OP_PRIVACY_PARAMS, true, true, ParamEffect.NEXT_PUBLISH_BATCH),
    PRICE("价格参数", "7.2", Feature.OP_PRIVACY_PARAMS, true, true, ParamEffect.NEXT_PUBLISH_BATCH),
    COMPLIANCE("报送达标参数", "7.3", Feature.OP_COMPLIANCE_PARAMS, true, false, ParamEffect.NEXT_CYCLE),
    NO_INVENTORY("无库存经营标记的参数", "7.4", Feature.OP_COMPLIANCE_PARAMS, true, false, ParamEffect.NEXT_CYCLE),
    INGEST("接入与数据质量参数", "7.5", Feature.OP_DATA_QUALITY, false, false, ParamEffect.IMMEDIATE),
    TRADE("交易参数", "7.6", Feature.OP_BILLING, true, false, ParamEffect.IMMEDIATE),
    OTHER("其他参数", "7.7", Feature.OP_ENTERPRISES, false, false, ParamEffect.IMMEDIATE);

    private final String label;
    private final String prdSection;
    private final Feature feature;
    private final boolean reviewRequired;
    private final boolean announce;
    private final ParamEffect effect;

    ParamGroup(String label, String prdSection, Feature feature, boolean reviewRequired, boolean announce,
            ParamEffect effect) {
        this.label = label;
        this.prdSection = prdSection;
        this.feature = feature;
        this.reviewRequired = reviewRequired;
        this.announce = announce;
        this.effect = effect;
    }

    public String label() {
        return label;
    }

    /** PRD 08 里的小节号，例如 7.1。 */
    public String prdSection() {
        return prdSection;
    }

    /** 这一组参数默认归权限矩阵里的哪一项功能管。 */
    public Feature feature() {
        return feature;
    }

    public boolean reviewRequired() {
        return reviewRequired;
    }

    /** 这一组参数的修改默认要不要在生效前公告并通知全部下游。 */
    public boolean announce() {
        return announce;
    }

    public ParamEffect effect() {
        return effect;
    }
}
