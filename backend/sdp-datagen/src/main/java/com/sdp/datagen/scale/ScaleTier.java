package com.sdp.datagen.scale;

/**
 * 三档数据规模，照 docs/dev/performance.md 第 4 节的表。
 */
public enum ScaleTier {

    S("日常开发、CI", 200, 5, 30, 6_000_000L),
    M("功能性能回归", 2_000, 50, 90, 170_000_000L),
    L("基线压测", 20_000, 500, 400, 7_600_000_000L);

    private final String purpose;
    private final int downstreamEnterprises;
    private final int pools;
    private final int historyDays;
    private final long documentedDetailRows;

    ScaleTier(String purpose, int downstreamEnterprises, int pools, int historyDays, long documentedDetailRows) {
        this.purpose = purpose;
        this.downstreamEnterprises = downstreamEnterprises;
        this.pools = pools;
        this.historyDays = historyDays;
        this.documentedDetailRows = documentedDetailRows;
    }

    /** 这一档是干什么用的。 */
    public String purpose() {
        return purpose;
    }

    public int downstreamEnterprises() {
        return downstreamEnterprises;
    }

    public int pools() {
        return pools;
    }

    public int historyDays() {
        return historyDays;
    }

    /** 第 4 节表里“明细行数”一列写的数（“约”多少）。只用来和模型算出来的数核对。 */
    public long documentedDetailRows() {
        return documentedDetailRows;
    }
}
