package com.sdp.common.params;

import static com.sdp.common.params.ParamDefinition.LoosenWhen.HIGHER;
import static com.sdp.common.params.ParamDefinition.LoosenWhen.LOWER;
import static com.sdp.common.params.ParamDefinition.RangeSource.DEV;
import static com.sdp.common.params.ParamDefinition.RangeSource.PRD;
import static com.sdp.common.params.ParamDefinition.RangeSource.PROTOTYPE;
import static com.sdp.common.params.ParamGroup.COMPLIANCE;
import static com.sdp.common.params.ParamGroup.DISCLOSURE;
import static com.sdp.common.params.ParamGroup.INGEST;
import static com.sdp.common.params.ParamGroup.NO_INVENTORY;
import static com.sdp.common.params.ParamGroup.OTHER;
import static com.sdp.common.params.ParamGroup.PRICE;
import static com.sdp.common.params.ParamGroup.TRADE;

import com.sdp.common.auth.Feature;
import com.sdp.common.params.ParamDefinition.ListOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * PRD 08 第 7 节“参数总表”里登记成键值型参数的各项。业务代码读参数时用这里的常量：
 * <pre>
 * int k = paramReader.snapshot().intValue(PlatformParams.DISCLOSURE_K);
 * </pre>
 *
 * <p>这里只登记定义，不实现参数背后的业务。默认值是 PRD 的建议值；PRD 标了〔待确认〕或“示例”的取暂定值
 * （{@link ParamDefinition#tentative()}）。PRD 那一节的每一行，要么在这里有对应的参数，要么列在
 * {@link #unregistered()} 里并写明留给哪个任务；{@code PlatformParamsPrdTest} 读 PRD 的原文逐行核对。
 *
 * <p>加一个参数：在这里加一个常量并放进 {@link #ALL}，在测试里补上它对应的 PRD 行。参数的编码会写进库里，
 * 定了以后不要改。
 */
public final class PlatformParams {

    /** 平台参数在“可复核的变更类型”里的编码。一个参数是这个类型下面的一个对象，对象键就是参数编码。 */
    public static final String CHANGE_TYPE = "PLATFORM_PARAM";

    /** 放宽披露的变更至少提前公告多少天，不能关闭公告。PRD 只说“生效前公告”，没有写天数；7 天是原型参数页上的值〔自行决定〕。 */
    public static final int LOOSEN_ANNOUNCE_MIN_DAYS = 7;

    /** 收紧类变更开着提前公告、又没有填天数时按多少天（业务方 2026-12-01 确认，OQ-284）。 */
    public static final int TIGHTEN_ANNOUNCE_DEFAULT_DAYS = 7;

    /** 提前公告开着时天数最少填多少（业务方 2026-12-01 确认，需求文档 21.18）。不提前公告的要关闭公告并填原因，没有“填 0”这种填法。 */
    public static final int ANNOUNCE_MIN_DAYS = 1;

    /** 提前公告的天数最多填多少（业务方 2026-12-01 确认，需求文档 21.19、21.20：收紧、放宽都是 60 天）。 */
    public static final int ANNOUNCE_MAX_DAYS = 60;

    // ---------------------------------------------------------------- 7.1 披露参数〔待确认 D-09〕

    public static final ParamDefinition DISCLOSURE_N_MIN = ParamDefinition.integer("disclosure.nMin", DISCLOSURE, "最小数据池企业数")
            .defaultValue(20).unit("家").range(5, 200, PROTOTYPE).loosenWhen(LOWER).prd("N_min", "20").tentative("D-09").build();
    public static final ParamDefinition DISCLOSURE_K = ParamDefinition.integer("disclosure.k", DISCLOSURE, "单元格最小贡献企业数")
            .defaultValue(5).unit("家").range(3, 50, PROTOTYPE).loosenWhen(LOWER).prd("k", "5").tentative("D-09").build();
    public static final ParamDefinition DISCLOSURE_DOMINANCE_1 = ParamDefinition.integer("disclosure.dominance1", DISCLOSURE, "优势度 1（最大一家占比上限）")
            .defaultValue(50).unit("%").range(20, 90, PROTOTYPE).loosenWhen(HIGHER).prd("优势度 1", "50%").tentative("D-09").build();
    public static final ParamDefinition DISCLOSURE_DOMINANCE_2 = ParamDefinition.integer("disclosure.dominance2", DISCLOSURE, "优势度 2（前两家合计占比上限）")
            .defaultValue(80).unit("%").range(30, 95, PROTOTYPE).loosenWhen(HIGHER).prd("优势度 2", "80%").tentative("D-09").build();
    public static final ParamDefinition DISCLOSURE_FINEST_TIME = ParamDefinition.choice("disclosure.finestTime", DISCLOSURE, "最细时间粒度")
            .option("DAY_T1", "日，T+1").option("DAY_T3", "日，T+3").option("WEEK", "周").option("TEN_DAY", "旬").option("MONTH", "月")
            .defaultValue("DAY_T1").loosenWhen(LOWER).prd("最细时间粒度", "日，T+1").tentative("D-09").build();
    public static final ParamDefinition DISCLOSURE_FINEST_REGION = ParamDefinition.choice("disclosure.finestRegion", DISCLOSURE, "最细地区粒度")
            .option("CITY", "地级市").option("PROVINCE", "省")
            .defaultValue("CITY").loosenWhen(LOWER).prd("最细地区粒度", "地级市").tentative("D-09").build();
    public static final ParamDefinition DISCLOSURE_TONNAGE_ROUNDING = ParamDefinition.choice("disclosure.tonnageRounding", DISCLOSURE, "吨位修约")
            .option("1", "取整到 1 吨").option("10", "取整到 10 吨").option("100", "取整到 100 吨")
            .defaultValue("1").loosenWhen(LOWER).prd("吨位修约", "取整到 1 吨").tentative("D-09").build();
    /** 各区间的下界：5,10,20,50 就是 5–9、10–19、20–49、50 以上。 */
    public static final ParamDefinition DISCLOSURE_CONTRIBUTOR_BANDS = ParamDefinition.intList("disclosure.contributorBands", DISCLOSURE, "企业数展示区间", ListOrder.ASCENDING)
            .defaultValue("5,10,20,50").unit("家").range(1, 100000, DEV).prd("企业数展示", "区间：5–9、10–19、20–49、50 以上").tentative("D-09").build();
    public static final ParamDefinition DISCLOSURE_POOL_CHANGE_FREQUENCY = ParamDefinition.choice("disclosure.poolChangeFrequency", DISCLOSURE, "池变更频率")
            .option("MONTHLY", "每自然月 1 次，下一周期起生效").option("QUARTERLY", "每季度 1 次，下一周期起生效")
            .defaultValue("MONTHLY").loosenWhen(LOWER).prd("池变更频率", "每自然月 1 次，下一周期起生效").tentative("D-16").build();
    public static final ParamDefinition DISCLOSURE_MIN_CHANGE_BATCH = ParamDefinition.integer("disclosure.minChangeBatch", DISCLOSURE, "最小变更批量")
            .defaultValue(10).unit("家").range(5, 50, PROTOTYPE).loosenWhen(LOWER).prd("最小变更批量", "10").tentative("D-09").build();
    /**
     * 品名以下查询的整周期的全平台默认值（PV-133、PV-61 的 V0.23，需求文档 21.23，业务方 2026-12-03 确认，OQ-324）。
     * 选项从细到粗排，越靠前越宽：调细是放宽（至少提前 7 天公告、不能关闭），调粗是收紧。不能配到日，不提供周。
     * 选项的编码和 {@link com.sdp.common.params.disclosure.DisclosureWholePeriod} 的名字一样。
     *
     * <p>各大类可以单独设（规则型变更 DISCLOSURE_GRANULARITY 里的 wholePeriod，不单独设的跟这个值），
     * 单独设的不得比这个值更细；实际执行的取两者里更粗的，读“实际执行的”用
     * {@code DisclosureGranularityReader.snapshot().effective(大类)}，不要直接读这个参数。
     *
     * <p>起步值旬是业务方 2026-12-01 确认的（N-89）。PRD 这一行还写着两处待确认（N-101：单独设走不走复核和公告、
     * 默认值改粗以后已单独设的品类怎么办），所以照 PRD 标成暂定；暂定的是这两处的做法，不是旬这个值。
     */
    public static final ParamDefinition DISCLOSURE_WHOLE_PERIOD = ParamDefinition.choice("disclosure.wholePeriod", DISCLOSURE, "品名以下查询的整周期（全平台默认值）")
            .option("TEN_DAY", "旬").option("MONTH", "月").option("QUARTER", "季").option("YEAR", "年")
            .defaultValue("TEN_DAY").loosenWhen(LOWER).prd("品名以下查询的整周期", "旬").tentative("N-101").build();
    /**
     * 规格归一引起的历史回补多久集中生效一次（PV-134）。选项从密到疏排，越靠前越宽。
     * 每旬 1 次是业务方 2026-12-01 确认的（需求文档 V0.14，N-89；V0.13 的起步值是每自然月 1 次）；
     * 生效日取每旬首日是需求文档的推断，仍待确认 N-89。
     */
    public static final ParamDefinition DISCLOSURE_BACKFILL_FREQUENCY = ParamDefinition.choice("disclosure.backfillFrequency", DISCLOSURE, "回补生效周期")
            .option("TEN_DAY", "每旬 1 次，生效日为每旬首日（每月 1 日、11 日、21 日）")
            .option("MONTHLY", "每自然月 1 次，生效日为每月 1 日").option("QUARTERLY", "每季度 1 次，生效日为季度首月 1 日")
            .defaultValue("TEN_DAY").loosenWhen(LOWER).prd("回补生效周期", "每旬 1 次，生效日为每旬首日（每月 1 日、11 日、21 日）").tentative("N-89").build();
    /**
     * 一个历史格子回补所需的涉及企业数（PV-134）。不得小于 k，见下面的约束。取值范围暂照最小变更批量〔自行决定〕。
     * 取 5（等于 k）是业务方 2026-12-01 确认的（需求文档 V0.14，N-89；V0.13 的起步值是 10）；
     * 企业数按什么范围数这些口径仍待确认 N-89，整节的取值又都待确认 D-09，所以还标成暂定。
     */
    public static final ParamDefinition DISCLOSURE_MIN_BACKFILL_BATCH = ParamDefinition.integer("disclosure.minBackfillBatch", DISCLOSURE, "最小回补批量")
            .defaultValue(5).unit("家").range(5, 50, DEV).loosenWhen(LOWER).prd("最小回补批量", "5，等于 k，不得小于 k").tentative("N-89").build();

    /**
     * 合并（上卷）以后可单独显示的成员少于这个数就整组上卷（PV-82、PV-111，PRD 08 第 3.2 节）。
     * 取 3 是业务方 2026-12-01 确认的（需求文档 V0.21，OQ-300）：从严起步，以后调小算放宽类变更，按放宽类流程公告。
     * 取值范围业务方没有给：下限 1 是上卷库的约束，上限 10 是开发定的〔自行决定，OQ-322〕。
     * 聚合时把这个值传给 RollupParams 是 T-M4-06 的事。
     */
    public static final ParamDefinition DISCLOSURE_ROLLUP_MIN_STANDALONE = ParamDefinition.integer("disclosure.rollupMinStandalone", DISCLOSURE, "上卷保留成员数")
            .defaultValue(3).unit("个").range(1, 10, DEV).loosenWhen(LOWER).prd("上卷保留成员数", "3").build();

    // ---------------------------------------------------------------- 7.2 价格参数〔待确认 D-15、N-03〕

    public static final ParamDefinition PRICE_K = ParamDefinition.integer("price.kPrice", PRICE, "价格单元格最小有价企业数")
            .defaultValue(8).unit("家").range(3, 50, PROTOTYPE).loosenWhen(LOWER).prd("k_价", "8，且不得低于 k").tentative("N-03").build();
    public static final ParamDefinition PRICE_DOMINANCE_1 = ParamDefinition.integer("price.dominance1", PRICE, "价格优势度 1")
            .defaultValue(50).unit("%").range(20, 90, PROTOTYPE).loosenWhen(HIGHER).prd("价格优势度", "50%、80%").tentative("N-03").build();
    public static final ParamDefinition PRICE_DOMINANCE_2 = ParamDefinition.integer("price.dominance2", PRICE, "价格优势度 2")
            .defaultValue(80).unit("%").range(30, 95, PROTOTYPE).loosenWhen(HIGHER).prd("价格优势度", "50%、80%").tentative("N-03").build();
    public static final ParamDefinition PRICE_OTHER_BRAND_MIN_BRANDS = ParamDefinition.integer("price.otherBrandMinBrands", PRICE, "“其他品牌”最少品牌数")
            .defaultValue(3).unit("个").range(2, 10, PROTOTYPE).loosenWhen(LOWER).prd("其他品牌构成", "至少 3 个品牌").tentative("N-03").build();
    public static final ParamDefinition PRICE_OTHER_BRAND_MAX_SHARE = ParamDefinition.integer("price.otherBrandMaxShare", PRICE, "“其他品牌”单一品牌占比上限")
            .defaultValue(50).unit("%").range(20, 80, PROTOTYPE).loosenWhen(HIGHER).prd("其他品牌构成", "单一品牌占比不超过 50%").tentative("N-03").build();
    public static final ParamDefinition PRICE_FINEST_TIME = ParamDefinition.choice("price.finestTime", PRICE, "价格最细时间粒度与延迟")
            .option("DAY_T1", "日，T+1").option("DAY_T3", "日，T+3").option("WEEK", "周").option("TEN_DAY", "旬")
            .defaultValue("DAY_T1").loosenWhen(LOWER).prd("价格最细时间粒度与延迟", "日，T+1").tentative("N-03").build();
    public static final ParamDefinition PRICE_ROUNDING = ParamDefinition.choice("price.rounding", PRICE, "价格修约")
            .option("10", "取整到 10 元/吨").option("50", "取整到 50 元/吨").option("100", "取整到 100 元/吨")
            .defaultValue("10").loosenWhen(LOWER).prd("价格修约", "取整到 10 元/吨").tentative("N-03").build();
    /** 两个分界值：30,60 就是低于 30%、30%–60%、高于 60%。 */
    public static final ParamDefinition PRICE_COVERAGE_BANDS = ParamDefinition.intList("price.coverageBands", PRICE, "价格覆盖率展示区间", ListOrder.ASCENDING)
            .defaultValue("30,60").unit("%").range(1, 99, DEV).prd("价格覆盖率展示", "区间：低于 30%、30%–60%、高于 60%").tentative("N-03").build();
    public static final ParamDefinition PRICE_REVIEW_CYCLE_MONTHS = ParamDefinition.integer("price.reviewCycleMonths", PRICE, "价格参数定期复核周期")
            .defaultValue(3).unit("个月").range(1, 12, DEV).announce(false).effect(ParamEffect.IMMEDIATE).prd("定期复核周期", "每季度").tentative(null).build();

    // ---------------------------------------------------------------- 7.3 报送达标参数〔待确认 N-34〕

    public static final ParamDefinition COMPLIANCE_CYCLE = ParamDefinition.choice("compliance.cycle", COMPLIANCE, "达标周期")
            .option("NATURAL_MONTH", "自然月").defaultValue("NATURAL_MONTH").prd("达标周期", "自然月").tentative("N-34").build();
    public static final ParamDefinition COMPLIANCE_REPORTING_DAYS = ParamDefinition.choice("compliance.reportingDays", COMPLIANCE, "应报送日")
            .option("WORKDAY", "工作日（剔除法定节假日，含调休上班日）").option("MON_TO_SAT", "周一至周六")
            .defaultValue("WORKDAY").prd("应报送日", "工作日（剔除法定节假日，含调休上班日）").tentative("N-34").build();
    public static final ParamDefinition COMPLIANCE_CUTOFF_TIME = ParamDefinition.time("compliance.cutoffTime", COMPLIANCE, "截止时点（业务日期次日）")
            .defaultValue("06:00").range("06:00", "10:00", PRD).prd("截止时点", "次日 06:00").tentative("N-34").build();
    public static final ParamDefinition COMPLIANCE_TIMELINESS_THRESHOLD = ParamDefinition.integer("compliance.timelinessThreshold", COMPLIANCE, "及时率阈值")
            .defaultValue(80).unit("%").range(70, 85, PRD).prd("及时率阈值", "80%").tentative("N-34").build();
    public static final ParamDefinition COMPLIANCE_MAX_CONSECUTIVE_MISSING = ParamDefinition.integer("compliance.maxConsecutiveMissing", COMPLIANCE, "最长连续缺报上限")
            .defaultValue(3).unit("个应报送日").range(3, 5, PRD).prd("最长连续缺报上限", "3").tentative("N-34").build();
    public static final ParamDefinition COMPLIANCE_MIN_REPORTING_DAYS = ParamDefinition.integer("compliance.minReportingDays", COMPLIANCE, "周期内最少应报送天数")
            .defaultValue(10).unit("天").range(10, 12, PRD).prd("周期内最少应报送天数", "10").tentative("N-34").build();
    public static final ParamDefinition COMPLIANCE_PUBLISH_DAY = ParamDefinition.integer("compliance.publishDay", COMPLIANCE, "结果发布日（次月几日）")
            .defaultValue(5).unit("日").range(5, 10, PRD).prd("结果发布日", "次月 5 日").tentative("N-34").build();
    public static final ParamDefinition COMPLIANCE_INTERRUPTION_DAYS = ParamDefinition.integer("compliance.interruptionDays", COMPLIANCE, "报送中断天数")
            .defaultValue(10).unit("个自然日").range(1, 90, DEV).prd("报送中断天数", "连续 10 个自然日").tentative("N-34").build();
    public static final ParamDefinition COMPLIANCE_AGGREGATE_MIN_HOUSEHOLDS = ParamDefinition.integer("compliance.aggregateMinHouseholds", COMPLIANCE, "汇总达标率最小户数")
            .defaultValue(5).unit("户").range(5, 10, PRD).prd("汇总达标率最小户数", "5").tentative("N-34").build();
    public static final ParamDefinition COMPLIANCE_MISSING_REMINDER_LEAD_HOURS = ParamDefinition.integer("compliance.missingReminderLeadHours", COMPLIANCE, "缺报提醒提前量")
            .defaultValue(2).unit("小时").range(1, 12, DEV).prd("缺报提醒提前量", "截止前 2 小时").tentative("N-34").build();

    // ---------------------------------------------------------------- 7.4 无库存经营标记的参数〔待确认 N-58〕

    public static final ParamDefinition NO_INVENTORY_DECLARE_DEADLINE_DAY = ParamDefinition.integer("noInventory.declareDeadlineDay", NO_INVENTORY, "申报截止日（周期第几日）")
            .defaultValue(15).unit("日").range(1, 28, DEV).prd("申报截止日", "周期第 15 日").tentative("N-58").build();
    public static final ParamDefinition NO_INVENTORY_VERIFY_WORKDAYS = ParamDefinition.integer("noInventory.verifyWorkdays", NO_INVENTORY, "核实时限")
            .defaultValue(5).unit("个工作日").range(1, 30, DEV).prd("核实时限", "5 个工作日").tentative("N-58").build();
    public static final ParamDefinition NO_INVENTORY_VALID_MONTHS = ParamDefinition.integer("noInventory.validMonths", NO_INVENTORY, "标记有效期")
            .defaultValue(12).unit("个月").range(1, 36, DEV).prd("标记有效期", "12 个月").tentative("N-58").build();
    public static final ParamDefinition NO_INVENTORY_REDECLARE_GAP_CYCLES = ParamDefinition.integer("noInventory.redeclareGapCycles", NO_INVENTORY, "主动撤销后再次申报的间隔")
            .defaultValue(3).unit("个周期").range(0, 12, DEV).prd("主动撤销后再次申报的间隔", "3 个周期").tentative("N-58").build();
    public static final ParamDefinition NO_INVENTORY_BAN_CYCLES = ParamDefinition.integer("noInventory.banCycles", NO_INVENTORY, "申报不实被撤销后的禁止期")
            .defaultValue(6).unit("个周期").range(0, 24, DEV).prd("申报不实被撤销后的禁止期", "6 个周期").tentative("N-58").build();
    public static final ParamDefinition NO_INVENTORY_REVIEW_TRIGGER_SNAPSHOT_DAYS = ParamDefinition.integer("noInventory.reviewTriggerSnapshotDays", NO_INVENTORY, "触发复核的库存快照天数")
            .defaultValue(3).unit("天").range(1, 31, DEV).prd("触发复核的库存快照天数", "一个周期内累计 3 天").tentative("N-58").build();
    public static final ParamDefinition NO_INVENTORY_INTERRUPTION_DAYS = ParamDefinition.integer("noInventory.interruptionDays", NO_INVENTORY, "无库存经营企业的报送中断与断传天数")
            .defaultValue(30).unit("个自然日").range(1, 180, DEV).prd("这类企业的报送中断与断传天数", "连续 30 个自然日").tentative("N-58").build();

    // ---------------------------------------------------------------- 7.5 接入与数据质量参数

    public static final ParamDefinition INGEST_TIMESTAMP_TOLERANCE_MINUTES = ParamDefinition.integer("ingest.timestampToleranceMinutes", INGEST, "时间戳允许偏差")
            .defaultValue(5).unit("分钟").range(1, 60, DEV).prd("时间戳允许偏差", "5 分钟").build();
    public static final ParamDefinition INGEST_BATCH_MAX_ROWS = ParamDefinition.integer("ingest.batchMaxRows", INGEST, "单次批量上限（行数）")
            .defaultValue(1000).unit("行").range(1, 10000, DEV).prd("单次批量上限", "1000 行").build();
    public static final ParamDefinition INGEST_BATCH_MAX_MEGABYTES = ParamDefinition.integer("ingest.batchMaxMegabytes", INGEST, "单次批量上限（大小）")
            .defaultValue(5).unit("MB").range(1, 50, DEV).prd("单次批量上限", "5 MB").build();
    public static final ParamDefinition INGEST_RATE_LIMIT_PER_SECOND = ParamDefinition.integer("ingest.rateLimitPerSecond", INGEST, "限流（每家企业每秒）")
            .defaultValue(20).unit("次").range(1, 1000, DEV).prd("限流", "每秒 20 次").build();
    public static final ParamDefinition INGEST_BACKFILL_WINDOW_DAYS = ParamDefinition.integer("ingest.backfillWindowDays", INGEST, "补传窗口")
            .defaultValue(90).unit("天").range(1, 365, DEV).prd("补传窗口", "最近 90 天").build();
    public static final ParamDefinition INGEST_DISCONNECT_DAYS = ParamDefinition.integer("ingest.disconnectDays", INGEST, "断传判定")
            .defaultValue(10).unit("天").range(1, 90, DEV).prd("断传判定", "连续 10 天无有效上传").build();
    public static final ParamDefinition INGEST_GRANULARITY_SWITCH_PER_MONTH = ParamDefinition.integer("ingest.granularitySwitchPerMonth", INGEST, "粒度切换频率（同一来源系统每月）")
            .defaultValue(1).unit("次").range(1, 31, DEV).prd("粒度切换频率", "每月最多一次").tentative("N-09").build();
    public static final ParamDefinition INGEST_RULE_TRIAL_LOOKBACK_DAYS = ParamDefinition.integer("ingest.ruleTrialLookbackDays", INGEST, "规则试算的回看天数")
            .defaultValue(7).unit("日").range(1, 90, DEV).prd("规则试算的回看天数", "近 7 日").build();
    public static final ParamDefinition INGEST_OUTER_DIAMETER_TOLERANCE_MM = ParamDefinition.decimal("ingest.outerDiameterToleranceMm", INGEST, "外径匹配容差", 2)
            .defaultValue("0.5").unit("mm").range("0", "10", DEV).prd("外径匹配容差", "0.5 mm").tentative(null).build();

    /**
     * 密钥轮换的并行期（T-M2-01 登记）。PRD 只写了“可配置”，没有给值：默认 7 天、范围 1 至 14 天取自原型
     * downstream/api-access.html 的轮换弹窗（可选 1、3、7、14 天，默认 7 天）。企业轮换时不选天数就用这个值。
     */
    public static final ParamDefinition INGEST_KEY_ROTATION_PARALLEL_DAYS = ParamDefinition.integer("ingest.keyRotationParallelDays", INGEST, "密钥轮换的并行期")
            .defaultValue(7).unit("天").range(1, 14, PROTOTYPE).prd("密钥轮换的并行期", "可配置").build();

    // ---------------------------------------------------------------- 7.6 交易参数

    public static final ParamDefinition TRADE_MIN_PURCHASE_QTY = ParamDefinition.integer("trade.minPurchaseQty", TRADE, "最小购买量")
            .defaultValue(20).unit("个名额").range(1, 1000, DEV).prd("最小购买量", "20").tentative("D-09").build();
    public static final ParamDefinition TRADE_HISTORY_DEPTH_MONTHS = ParamDefinition.integer("trade.historyDepthMonths", TRADE, "历史数据深度")
            .defaultValue(12).unit("个月").range(1, 60, DEV).prd("历史数据深度", "12 个月").build();
    /** 原型把它放在防反推参数页上：防止用轮换的办法遍历全部企业。 */
    public static final ParamDefinition TRADE_REPLACE_RATIO_MAX = ParamDefinition.integer("trade.replaceRatioMax", TRADE, "每周期可替换比例上限")
            .defaultValue(20).unit("%").range(5, 50, PROTOTYPE).loosenWhen(HIGHER).feature(Feature.OP_PRIVACY_PARAMS).announce(true)
            .effect(ParamEffect.NEXT_CYCLE).prd("每周期可替换比例", "不超过在用名额的 20%").tentative("D-16").build();
    public static final ParamDefinition TRADE_RENEWAL_REMINDER_DAYS = ParamDefinition.intList("trade.renewalReminderDays", TRADE, "续费提醒（到期前几天）", ListOrder.DESCENDING)
            .defaultValue("30,7,1").unit("天").range(1, 365, DEV).reviewRequired(false).prd("续费提醒", "到期前 30、7、1 天").build();
    public static final ParamDefinition TRADE_EXPORT_RETENTION_DAYS = ParamDefinition.integer("trade.exportRetentionDays", TRADE, "导出文件保留期")
            .defaultValue(7).unit("天").range(1, 90, DEV).feature(Feature.OP_AUDIT_LOG).reviewRequired(false).prd("导出文件保留期", "7 天").build();

    // ---------------------------------------------------------------- 7.7 其他参数

    public static final ParamDefinition OTHER_EXIT_COOLING_OFF_DAYS = ParamDefinition.integer("other.exitCoolingOffDays", OTHER, "退出冷静期")
            .defaultValue(7).unit("天").range(0, 90, DEV).prd("退出冷静期", "7 天").tentative("D-12").build();
    public static final ParamDefinition OTHER_CATEGORY_CHANGE_NOTICE_DAYS = ParamDefinition.integer("other.categoryChangeNoticeDays", OTHER, "大类变更公示期")
            .defaultValue(30).unit("天").range(0, 180, DEV).feature(Feature.OP_MASTER_DATA).prd("大类变更公示期", "30 天").tentative(null).build();
    public static final ParamDefinition OTHER_DECLARATION_CHECK_MONTHS = ParamDefinition.integer("other.declarationCheckMonths", OTHER, "申报核对的阈值（连续月数）")
            .defaultValue(3).unit("个月").range(1, 24, DEV).feature(Feature.OP_NS_DOWNSTREAM).prd("申报核对的阈值", "连续 3 个月").tentative(null).build();
    public static final ParamDefinition OTHER_DECLARATION_CHECK_SHARE_PERCENT = ParamDefinition.integer("other.declarationCheckSharePercent", OTHER, "申报核对的阈值（占比）")
            .defaultValue(10).unit("%").range(1, 100, DEV).feature(Feature.OP_NS_DOWNSTREAM).prd("申报核对的阈值", "占比 10%").tentative(null).build();
    /** PRD：不少于 6 个月，建议业务审计日志 3 年。默认取建议的 3 年，下限是 6 个月。 */
    public static final ParamDefinition OTHER_AUDIT_LOG_RETENTION_MONTHS = ParamDefinition.integer("other.auditLogRetentionMonths", OTHER, "审计日志保留期")
            .defaultValue(36).unit("个月").range(6, 120, PRD).feature(Feature.OP_AUDIT_LOG).reviewRequired(true).prd("审计日志保留期", "不少于 6 个月，建议业务审计日志 3 年").build();
    public static final ParamDefinition OTHER_DETAIL_ONLINE_RETENTION_YEARS = ParamDefinition.integer("other.detailOnlineRetentionYears", OTHER, "明细在线保留期")
            .defaultValue(3).unit("年").range(1, 10, DEV).feature(Feature.OP_AUDIT_LOG).reviewRequired(true).prd("明细在线保留期", "3 年").build();

    private static final List<ParamDefinition> ALL = List.of(
            DISCLOSURE_N_MIN, DISCLOSURE_K, DISCLOSURE_DOMINANCE_1, DISCLOSURE_DOMINANCE_2, DISCLOSURE_FINEST_TIME,
            DISCLOSURE_FINEST_REGION, DISCLOSURE_TONNAGE_ROUNDING, DISCLOSURE_CONTRIBUTOR_BANDS,
            DISCLOSURE_POOL_CHANGE_FREQUENCY, DISCLOSURE_MIN_CHANGE_BATCH, DISCLOSURE_WHOLE_PERIOD,
            DISCLOSURE_BACKFILL_FREQUENCY, DISCLOSURE_MIN_BACKFILL_BATCH, DISCLOSURE_ROLLUP_MIN_STANDALONE,
            PRICE_K, PRICE_DOMINANCE_1, PRICE_DOMINANCE_2, PRICE_OTHER_BRAND_MIN_BRANDS, PRICE_OTHER_BRAND_MAX_SHARE,
            PRICE_FINEST_TIME, PRICE_ROUNDING, PRICE_COVERAGE_BANDS, PRICE_REVIEW_CYCLE_MONTHS,
            COMPLIANCE_CYCLE, COMPLIANCE_REPORTING_DAYS, COMPLIANCE_CUTOFF_TIME, COMPLIANCE_TIMELINESS_THRESHOLD,
            COMPLIANCE_MAX_CONSECUTIVE_MISSING, COMPLIANCE_MIN_REPORTING_DAYS, COMPLIANCE_PUBLISH_DAY,
            COMPLIANCE_INTERRUPTION_DAYS, COMPLIANCE_AGGREGATE_MIN_HOUSEHOLDS, COMPLIANCE_MISSING_REMINDER_LEAD_HOURS,
            NO_INVENTORY_DECLARE_DEADLINE_DAY, NO_INVENTORY_VERIFY_WORKDAYS, NO_INVENTORY_VALID_MONTHS,
            NO_INVENTORY_REDECLARE_GAP_CYCLES, NO_INVENTORY_BAN_CYCLES, NO_INVENTORY_REVIEW_TRIGGER_SNAPSHOT_DAYS,
            NO_INVENTORY_INTERRUPTION_DAYS,
            INGEST_TIMESTAMP_TOLERANCE_MINUTES, INGEST_BATCH_MAX_ROWS, INGEST_BATCH_MAX_MEGABYTES,
            INGEST_RATE_LIMIT_PER_SECOND, INGEST_BACKFILL_WINDOW_DAYS, INGEST_DISCONNECT_DAYS,
            INGEST_GRANULARITY_SWITCH_PER_MONTH, INGEST_RULE_TRIAL_LOOKBACK_DAYS, INGEST_OUTER_DIAMETER_TOLERANCE_MM,
            INGEST_KEY_ROTATION_PARALLEL_DAYS,
            TRADE_MIN_PURCHASE_QTY, TRADE_HISTORY_DEPTH_MONTHS, TRADE_REPLACE_RATIO_MAX, TRADE_RENEWAL_REMINDER_DAYS,
            TRADE_EXPORT_RETENTION_DAYS,
            OTHER_EXIT_COOLING_OFF_DAYS, OTHER_CATEGORY_CHANGE_NOTICE_DAYS, OTHER_DECLARATION_CHECK_MONTHS,
            OTHER_DECLARATION_CHECK_SHARE_PERCENT, OTHER_AUDIT_LOG_RETENTION_MONTHS,
            OTHER_DETAIL_ONLINE_RETENTION_YEARS);

    private static final Map<String, ParamDefinition> BY_CODE;

    static {
        Map<String, ParamDefinition> byCode = new LinkedHashMap<>();
        for (ParamDefinition definition : ALL) {
            if (byCode.put(definition.code(), definition) != null) {
                throw new IllegalStateException("参数编码重复：" + definition.code());
            }
        }
        BY_CODE = Collections.unmodifiableMap(byCode);
    }

    /**
     * 参数之间的约束。提交和复核时，新值要同时满足和相关参数现行取值、在途变更的约束：
     * 这样不管两条变更谁先生效，任何时刻生效的一组取值都满足约束。
     */
    private static final List<ParamConstraint> CONSTRAINTS = List.of(
            new ParamConstraint(DISCLOSURE_K, DISCLOSURE_N_MIN, "k 不能大于最小数据池企业数 N_min"),
            new ParamConstraint(DISCLOSURE_K, PRICE_K, "价格的最小有价企业数 k_价不能低于 k"),
            new ParamConstraint(DISCLOSURE_K, DISCLOSURE_MIN_BACKFILL_BATCH, "最小回补批量不能小于 k"),
            new ParamConstraint(DISCLOSURE_DOMINANCE_1, DISCLOSURE_DOMINANCE_2, "优势度 1 不能大于优势度 2"),
            new ParamConstraint(PRICE_DOMINANCE_1, PRICE_DOMINANCE_2, "价格优势度 1 不能大于价格优势度 2"));

    /**
     * PRD 08 第 7 节里没有登记成键值型参数的行，和原因、留给哪个任务。
     *
     * @param section PRD 的小节号
     * @param row     那一行第一格的原文
     * @param reason  为什么现在不登记
     * @param leftTo  留给哪个任务
     */
    public record Unregistered(String section, String row, String reason, String leftTo) {
    }

    private static final List<Unregistered> UNREGISTERED = List.of(
            new Unregistered("7.1", "数量修约", "按品名配置，是品名上的属性，不是一个全局的值；PRD 没有给值（N-50）", "T-M4-03"),
            new Unregistered("7.1", "分品类的最细地区、时间、规格层级", "按大类单独配置的整份内容，已按规则型变更 DISCLOSURE_GRANULARITY 登记，不是这张表里的标量参数", "T-M4-03"),
            new Unregistered("7.2", "分品名的合理价格区间", "按品名维护的整份内容；原型里是调整即时生效，不走这里的复核", "T-M4-08"),
            new Unregistered("7.6", "基础单价、阶梯单价、周期折扣", "商品与价格是整份规则，按规则型变更登记；数值由业务方定（D-15）", "T-M3-01"),
            new Unregistered("7.6", "加购截单时点", "PRD 没有给值（N-27）", "T-M3-09"),
            new Unregistered("7.6", "待支付订单的自动取消时限", "PRD 没有给值", "T-M3-03"),
            new Unregistered("7.6", "导出配额", "按企业、按账号设的上限，不是一个全局的值", "T-M5-05"),
            new Unregistered("7.7", "退出后明细删除时限", "PRD 只写了“示例”，没有给值（D-12）", "T-M7-06"),
            new Unregistered("7.7", "非钢材规模档", "分界值是一组一起变的规则，按规则型变更登记（N-83）", "T-M1-10"),
            new Unregistered("7.7", "邀请链接有效期、重发次数上限、催办频率上限", "PRD 只写了“可配置”，没有给值", "T-M6-02"),
            new Unregistered("7.7", "明细访问工单的时限", "提交工单时指定；上限 PRD 没有给值", "T-M7-03"));

    private PlatformParams() {
    }

    /** 登记的全部参数，顺序是 PRD 里的顺序。 */
    public static List<ParamDefinition> all() {
        return ALL;
    }

    public static Optional<ParamDefinition> find(String code) {
        return Optional.ofNullable(BY_CODE.get(code));
    }

    public static List<ParamDefinition> ofGroup(ParamGroup group) {
        List<ParamDefinition> result = new ArrayList<>();
        for (ParamDefinition definition : ALL) {
            if (definition.group() == group) {
                result.add(definition);
            }
        }
        return result;
    }

    public static List<ParamConstraint> constraints() {
        return CONSTRAINTS;
    }

    public static List<Unregistered> unregistered() {
        return UNREGISTERED;
    }
}
