package com.sdp.masterdata.change;

/**
 * 一项变更生效以后，已经入库的历史数据怎么办。前四种是原型影响评估里的四种说法；后两种是 V0.13 分出来的
 * （PRD 08 第 1.7 节）：只有 {@link #BACKFILL_BATCH} 进归一回补批次，别的都照原来的规则。排在后面的更要紧，
 * 一张变更单取它各个操作里最要紧的那一种。
 */
public enum HistoryTreatment {

    NONE("不涉及"),
    NO_RECALC("不重算"),
    NEVER_RECALC("不能重算"),
    RECALC_ON_REQUEST("可以申请重算"),
    /** 标准化深度提升后整层开放的回补：照 MD-11 原来的规则，不进归一回补批次。 */
    LAYER_OPEN("按原规则整层开放"),
    /** 规格归一引起的历史回补：复核通过后生成待回补项，到回补生效日按批判定（PV-134、MD-42）。 */
    BACKFILL_BATCH("进入归一回补批次");

    private final String label;

    HistoryTreatment(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 在不在归一回补的适用范围内。 */
    public boolean inBackfillScope() {
        return this == BACKFILL_BATCH;
    }
}
