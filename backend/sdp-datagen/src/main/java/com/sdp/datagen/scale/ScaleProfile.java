package com.sdp.datagen.scale;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * 一档规模下要造多少：企业数、数据池数、历史天数，以及由 {@link ScaleAssumptions} 和 {@link SizeClass} 推出来的各种行数。
 * 只做算术，不碰数据库。各个域的生成器按它决定造多少行。
 *
 * <p>哪些数是文档写明的、哪些是折算出来的：
 * <ul>
 *   <li>下游企业数、数据池数、历史天数：第 4 节的表；</li>
 *   <li>规模档的家数：下游企业数按第 1 节的 70%、25%、5% 分，分出来是整数、加起来正好等于总数；</li>
 *   <li>销售、库存的明细行数：各档家数乘以第 1 节的单家日均，再乘天数。口径和第 4 节一样：每家每天都报；</li>
 *   <li>企业日粒度事实、企业物料映射：第 1 节只有基线总量，这里按下游企业数等比例折算〔自行决定〕；</li>
 *   <li>名额日台账：第 1 节只有基线总量，这里按数据池数等比例折算〔自行决定〕；</li>
 *   <li>上传报文的批数：第 2.1 节规定单次不超过 1000 行，这里算的是“每家每天销售、库存各报一次，超过 1000 行的拆开”
 *       至少要多少批〔自行决定〕。</li>
 * </ul>
 */
public final class ScaleProfile {

    private final String name;
    private final ScaleTier tier;
    private final int downstreamEnterprises;
    private final int pools;
    private final int historyDays;
    private final Map<SizeClass, Integer> sizeCounts;

    private ScaleProfile(String name, ScaleTier tier, int downstreamEnterprises, int pools, int historyDays) {
        if (downstreamEnterprises < 1 || pools < 1 || historyDays < 1) {
            throw new IllegalArgumentException("下游企业数、数据池数、历史天数都要大于 0");
        }
        this.name = name;
        this.tier = tier;
        this.downstreamEnterprises = downstreamEnterprises;
        this.pools = pools;
        this.historyDays = historyDays;
        SizeClass[] classes = SizeClass.values();
        int[] weights = new int[classes.length];
        for (int i = 0; i < classes.length; i++) {
            weights[i] = classes[i].sharePermille();
        }
        long[] counts = Apportion.split(downstreamEnterprises, weights);
        Map<SizeClass, Integer> bySize = new EnumMap<>(SizeClass.class);
        for (int i = 0; i < classes.length; i++) {
            bySize.put(classes[i], (int) counts[i]);
        }
        this.sizeCounts = Collections.unmodifiableMap(bySize);
    }

    /** 第 4 节表里的一档。 */
    public static ScaleProfile of(ScaleTier tier) {
        return new ScaleProfile(tier.name(), tier, tier.downstreamEnterprises(), tier.pools(), tier.historyDays());
    }

    /** 不在三档里的规模，只给自动化测试造一小批用。 */
    public static ScaleProfile custom(String name, int downstreamEnterprises, int pools, int historyDays) {
        return new ScaleProfile(name, null, downstreamEnterprises, pools, historyDays);
    }

    /** 档位的名字：S、M、L，或者测试自己起的名字。 */
    public String name() {
        return name;
    }

    /** 是三档里的哪一档；测试自定的规模为 null。 */
    public ScaleTier tier() {
        return tier;
    }

    /** 下游企业数（有下游身份的企业，含同时有上游身份的）。 */
    public int downstreamEnterprises() {
        return downstreamEnterprises;
    }

    /** 数据池数，也就是有效的上游购买主体数（第 1 节：上游企业数就是数据池数）。 */
    public int pools() {
        return pools;
    }

    public int historyDays() {
        return historyDays;
    }

    /** 这一规模档有多少家下游企业。三档加起来等于 {@link #downstreamEnterprises()}。 */
    public int enterprises(SizeClass size) {
        return sizeCounts.get(size);
    }

    /** 全部下游企业一天的销售明细行数。 */
    public long salesRowsPerDay() {
        long rows = 0;
        for (SizeClass size : SizeClass.values()) {
            rows += (long) enterprises(size) * size.salesRowsPerDay();
        }
        return rows;
    }

    /** 全部下游企业一天的库存明细行数。 */
    public long inventoryRowsPerDay() {
        long rows = 0;
        for (SizeClass size : SizeClass.values()) {
            rows += (long) enterprises(size) * size.inventoryRowsPerDay();
        }
        return rows;
    }

    /** 整个历史窗口的销售明细行数。 */
    public long salesRows() {
        return salesRowsPerDay() * historyDays;
    }

    /** 整个历史窗口的库存明细行数。 */
    public long inventoryRows() {
        return inventoryRowsPerDay() * historyDays;
    }

    /** 整个历史窗口的明细行数（销售加库存），对应第 4 节表里的“明细行数”。 */
    public long detailRows() {
        return salesRows() + inventoryRows();
    }

    /** 整个历史窗口至少要多少批销售上传报文。 */
    public long salesUploadBatches() {
        long perDay = 0;
        for (SizeClass size : SizeClass.values()) {
            perDay += (long) enterprises(size) * batches(size.salesRowsPerDay());
        }
        return perDay * historyDays;
    }

    /** 整个历史窗口至少要多少批库存上传报文。 */
    public long inventoryUploadBatches() {
        long perDay = 0;
        for (SizeClass size : SizeClass.values()) {
            perDay += (long) enterprises(size) * batches(size.inventoryRowsPerDay());
        }
        return perDay * historyDays;
    }

    /** 整个历史窗口的企业日粒度事实行数（按下游企业数折算）。 */
    public long factRows() {
        return scaleByDownstream(ScaleAssumptions.BASELINE_FACT_ROWS_PER_DAY) * historyDays;
    }

    /** 整个历史窗口的名额日台账行数（按数据池数折算）。 */
    public long quotaLedgerRows() {
        return ScaleAssumptions.BASELINE_QUOTA_LEDGER_ROWS_PER_DAY * pools / ScaleAssumptions.BASELINE_POOLS
                * historyDays;
    }

    /** 企业物料映射的条数（按下游企业数折算，和历史天数无关）。 */
    public long materialMappings() {
        return scaleByDownstream(ScaleAssumptions.BASELINE_MATERIAL_MAPPINGS);
    }

    private long scaleByDownstream(long baseline) {
        return baseline * downstreamEnterprises / ScaleAssumptions.BASELINE_DOWNSTREAM;
    }

    private static long batches(int rowsPerDay) {
        return (rowsPerDay + ScaleAssumptions.UPLOAD_BATCH_MAX_ROWS - 1) / ScaleAssumptions.UPLOAD_BATCH_MAX_ROWS;
    }

    @Override
    public String toString() {
        return "ScaleProfile[" + name + "：下游 " + downstreamEnterprises + " 家，数据池 " + pools + " 个，"
                + historyDays + " 天]";
    }
}
