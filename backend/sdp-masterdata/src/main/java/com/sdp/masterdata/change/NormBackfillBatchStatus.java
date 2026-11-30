package com.sdp.masterdata.change;

/** 归一回补批次的状态，照 PRD 05 的 NORM_BACKFILL_BATCH。这里只建“待执行”的批次，后面三种由批次的执行（T-M4-10）改。 */
public enum NormBackfillBatchStatus {

    PENDING("待执行"),
    RUNNING("执行中"),
    PUBLISHED("已发布"),
    CHECK_FAILED("检查未通过");

    private final String label;

    NormBackfillBatchStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
