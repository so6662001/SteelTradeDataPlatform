package com.sdp.datagen.scale;

/**
 * docs/dev/performance.md 第 1 节“规模假设”里的数，原样抄在这里。规模档的占比和单家日均行数在 {@link SizeClass}。
 *
 * <p>第 1 节只给了基线规模（下游 2 万家、数据池 500 个）下的总量，没说别的规模怎么折算。
 * 这里按“和下游企业数成正比”或者“和数据池数成正比”折算〔自行决定〕，哪一项按哪个折算见 {@link ScaleProfile}。
 */
public final class ScaleAssumptions {

    /** 基线规模：下游活跃企业数。 */
    public static final int BASELINE_DOWNSTREAM = 20_000;
    /** 设计余量：下游活跃企业数。 */
    public static final int DESIGN_DOWNSTREAM = 50_000;
    /** 基线规模：上游企业数，也就是数据池数。 */
    public static final int BASELINE_POOLS = 500;
    /** 设计余量：数据池数。 */
    public static final int DESIGN_POOLS = 2_000;

    /** 基线规模下每天的销售明细行数（文档写的是取整以后的数）。 */
    public static final long BASELINE_SALES_ROWS_PER_DAY = 3_000_000L;
    /** 基线规模下每天的库存明细行数（文档写的是取整以后的数）。 */
    public static final long BASELINE_INVENTORY_ROWS_PER_DAY = 16_000_000L;
    /** 基线规模下每天的企业日粒度事实行数。 */
    public static final long BASELINE_FACT_ROWS_PER_DAY = 9_500_000L;
    /** 基线规模下每天的名额日台账行数。 */
    public static final long BASELINE_QUOTA_LEDGER_ROWS_PER_DAY = 100_000L;
    /** 基线规模下企业物料映射的总条数。 */
    public static final long BASELINE_MATERIAL_MAPPINGS = 40_000_000L;
    /** 基线规模下一年的明细行数（销售加库存）。 */
    public static final long BASELINE_DETAIL_ROWS_PER_YEAR = 6_900_000_000L;

    /** 上传接口单次批量的行数上限（第 2.1 节）。上传报文至少要分成多少批按它算。 */
    public static final int UPLOAD_BATCH_MAX_ROWS = 1_000;

    private ScaleAssumptions() {
    }
}
