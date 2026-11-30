package com.sdp.enterprise.listing;

/** 运营记录企业的说明时选的结果（PG-O05）。 */
public enum ExplainOutcome {

    /** 企业已更正申报：企业自己在下游经销端改了画像，平台不代改。 */
    CORRECTED("企业已更正申报", CheckStatus.CORRECTED),

    /** 企业说明了原因，申报不用改。 */
    EXPLAINED("企业说明了原因，申报不用改", CheckStatus.EXPLAINED),

    /** 继续跟进：只记下说明，状态不变。 */
    FOLLOW_UP("继续跟进", null);

    private final String label;
    private final CheckStatus target;

    ExplainOutcome(String label, CheckStatus target) {
        this.label = label;
        this.target = target;
    }

    public String label() {
        return label;
    }

    /** 记下以后的状态；current 是现在的状态。 */
    public CheckStatus next(CheckStatus current) {
        return target == null ? current : target;
    }
}
