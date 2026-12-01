package com.sdp.disclosure;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;

/**
 * 披露判定内核。全部是纯函数：同样的输入永远得到同样的输出，不读数据库、不读参数中心、不记日志。
 *
 * <p>方法按 PRD 08 第 1.1 节的判定顺序排，调用方（查询引擎）要按这个顺序用，中间插进它自己的步骤：
 *
 * <ol>
 *   <li>第 3、5 步的比较：{@link #judgePool}（数成员是引擎的事）</li>
 *   <li>第 6 步两级聚合的第二级：{@link #aggregate}</li>
 *   <li>第 7 步门槛判定：{@link #judge}；价格用 {@link #judgePrice}</li>
 *   <li>第 8、9、9a 步（合并、上卷、补充屏蔽、上下级地区的追加屏蔽）不在这里：引擎用
 *       {@link CellContributions#combine}、{@link CellContributions#minus} 得到新格子的贡献，
 *       再回到第 6、7 步</li>
 *   <li>第 10 步比率类指标：{@link #judgeDerived}</li>
 *   <li>第 11 步（时间序列用同一层级）不在这里</li>
 *   <li>第 12 步展示处理：{@link #present}、{@link #presentContributorBand}</li>
 * </ol>
 *
 * <p>格子不用经过中间那些步骤时（只有一个格子、不合并），{@link #disclose} 一次做完第 6、7、12 步。
 */
public final class DisclosureKernel {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private DisclosureKernel() {
    }

    /**
     * 第 3、5 步：数据池的有效企业数、某个资格大类的品类有效池家数，是不是不少于 N_min（PV-01、PV-119）。
     *
     * @param effectiveEnterpriseCount 按业务日期当日生效的成员数出来的家数，由调用方数好
     */
    public static PoolVerdict judgePool(int effectiveEnterpriseCount, DisclosureParams params) {
        Objects.requireNonNull(params, "门槛不能为空");
        if (effectiveEnterpriseCount < 0) {
            throw new IllegalArgumentException("企业数不能是负数");
        }
        int shortfall = Math.max(0, params.nMin() - effectiveEnterpriseCount);
        return new PoolVerdict(shortfall == 0, shortfall);
    }

    /**
     * 第 6 步：把“单元格 + 企业”的贡献聚合到单元格，得到合计、贡献企业数、最大值、前两大之和。
     */
    public static CellStats aggregate(CellContributions contributions) {
        Objects.requireNonNull(contributions, "贡献不能为空");
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal largest = BigDecimal.ZERO;
        BigDecimal secondLargest = BigDecimal.ZERO;
        int count = 0;
        for (BigDecimal amount : contributions.amounts()) {
            count++;
            total = total.add(amount);
            BigDecimal magnitude = amount.abs();
            if (magnitude.compareTo(largest) > 0) {
                secondLargest = largest;
                largest = magnitude;
            } else if (magnitude.compareTo(secondLargest) > 0) {
                secondLargest = magnitude;
            }
        }
        return new CellStats(contributions.measure(), total, count, largest, largest.add(secondLargest));
    }

    /**
     * 第 7 步：量指标（销量、库存量）的门槛判定，用 k 和两个优势度（PV-02、PV-03）。
     * 销量和库存各有各的贡献，各调一次，互不影响（PV-05）；吨位和数量也是（PV-89）。
     *
     * @throws IllegalArgumentException 传进来的是有价销量时：价格要用 {@link #judgePrice}
     */
    public static Verdict judge(CellStats stats, DisclosureParams params) {
        Objects.requireNonNull(stats, "聚合结果不能为空");
        Objects.requireNonNull(params, "门槛不能为空");
        if (stats.measure().kind() == MeasureKind.PRICED_SALES) {
            throw new IllegalArgumentException("价格用 judgePrice 判定：门槛是 k_价和价格优势度，量被屏蔽时价格也要屏蔽");
        }
        return judgeAgainst(stats, params.volumeThresholds());
    }

    /**
     * 价格这个格子的判定（PRD 08 第 1.2 节“量与价格”，PV-50、PV-51、PV-53）：有价企业数不少于 k_价，
     * 按有价销量算的两个优势度不超限；量被屏蔽的格子，价格一并屏蔽。价格被屏蔽不影响量，所以这里不改量的结果。
     *
     * @param pricedSales   有价销量的聚合结果
     * @param volumeVerdict 同一个格子销量最后能不能披露（做完合并、补充屏蔽以后的结果）
     */
    public static Verdict judgePrice(CellStats pricedSales, Verdict volumeVerdict, DisclosureParams params) {
        Objects.requireNonNull(pricedSales, "有价销量的聚合结果不能为空");
        Objects.requireNonNull(volumeVerdict, "量的判定结果不能为空");
        Objects.requireNonNull(params, "门槛不能为空");
        if (pricedSales.measure().kind() != MeasureKind.PRICED_SALES) {
            throw new IllegalArgumentException("价格按有价销量判定，传进来的不是有价销量");
        }
        if (!volumeVerdict.disclosable()) {
            return Verdict.SUPPRESSED;
        }
        return judgeAgainst(pricedSales, params.priceThresholds());
    }

    /**
     * 按给定的门槛判定一个格子。{@link #judge}、{@link #judgePrice} 用的就是它；别的要“企业数不少于某个数、
     * 并且满足优势度”的地方（归一回补的最小回补批量，PV-134）也用它。
     *
     * <p>规则（照 PV-02、PV-03 的原文，判定用没取整的精确值）：
     * <ul>
     *   <li>贡献企业数小于最少企业数：屏蔽。等于就过。</li>
     *   <li>最大一家占比大于优势度 1，或者前两家合计占比大于优势度 2：屏蔽。等于就过。</li>
     * </ul>
     *
     * <p>有负数贡献时 PRD 没有写，取严的一边〔自行决定：从严〕：合计不是正数的屏蔽；最大一家、前两家按绝对值取，
     * 占比的分母是合计。没有负数时和 PRD 的写法完全一样。
     */
    public static Verdict judgeAgainst(CellStats stats, CellThresholds thresholds) {
        Objects.requireNonNull(stats, "聚合结果不能为空");
        Objects.requireNonNull(thresholds, "门槛不能为空");
        if (stats.contributorCount() < thresholds.minContributors()) {
            return Verdict.SUPPRESSED;
        }
        BigDecimal total = stats.total();
        // 合计不是正数时，下面按乘法比占比也一定是“超过”；这里单独写出来，是不让这条规则靠比较的写法顺带成立
        if (total.signum() <= 0) {
            return Verdict.SUPPRESSED;
        }
        if (exceedsShare(stats.top1(), total, thresholds.dominance1Percent())
                || exceedsShare(stats.top2Sum(), total, thresholds.dominance2Percent())) {
            return Verdict.SUPPRESSED;
        }
        return Verdict.DISCLOSABLE;
    }

    /**
     * 第 10 步：比率类指标（可销天数、占比、同比、环比，以及涨跌额、价差这类派生指标）。
     * 分子、分母等任何一个操作数被屏蔽，指标屏蔽（PV-04、PV-54）。
     *
     * @param operands 各操作数最后能不能披露（做完合并、补充屏蔽以后的结果），至少一个
     */
    public static Verdict judgeDerived(Collection<Verdict> operands) {
        Objects.requireNonNull(operands, "操作数不能为空");
        if (operands.isEmpty()) {
            throw new IllegalArgumentException("比率类指标至少有一个操作数");
        }
        Verdict result = Verdict.DISCLOSABLE;
        for (Verdict operand : operands) {
            Objects.requireNonNull(operand, "操作数的判定结果不能为空");
            if (!operand.disclosable()) {
                result = Verdict.SUPPRESSED;
            }
        }
        return result;
    }

    /**
     * 第 12 步：吨位的格子给上游看的样子。数值按参数里的吨位修约取整，企业数换成区间。
     *
     * <p>出数之前再按门槛判一次：finalVerdict 说可以披露、但聚合结果过不了门槛的，照样屏蔽。
     * 调用方中间的步骤只能把格子从“可以披露”改成“不披露”，改不回来。
     *
     * @param finalVerdict 这个格子最后能不能披露（做完第 8 至 11 步以后的结果）
     * @throws IllegalArgumentException 按数量计量的格子（取整精度按品名配置，要用带取整规则的那个方法）；
     *                                  有价销量（合计不披露，PV-52）
     */
    public static CellDisclosure present(CellStats stats, Verdict finalVerdict, DisclosureParams params) {
        Objects.requireNonNull(stats, "聚合结果不能为空");
        Objects.requireNonNull(params, "门槛不能为空");
        if (stats.measure().metering().type() != Metering.Type.TONNAGE) {
            throw new IllegalArgumentException("按数量计量的格子要给出这个品名的取整规则");
        }
        return present(stats, finalVerdict, params, params.tonnageRoundingRule(), params.volumeThresholds());
    }

    /**
     * 第 12 步：按数量计量的格子（非钢材）给上游看的样子。数量的取整精度按品名配置（PV-25），由调用方传进来。
     *
     * @throws IllegalArgumentException 吨位的格子（吨位的取整只取参数里的吨位修约，不接受另传）；有价销量
     */
    public static CellDisclosure present(CellStats stats, Verdict finalVerdict, DisclosureParams params,
                                         RoundingRule quantityRounding) {
        Objects.requireNonNull(stats, "聚合结果不能为空");
        Objects.requireNonNull(params, "门槛不能为空");
        Objects.requireNonNull(quantityRounding, "取整规则不能为空");
        if (stats.measure().metering().type() != Metering.Type.QUANTITY) {
            throw new IllegalArgumentException("吨位的取整只取参数里的吨位修约");
        }
        return present(stats, finalVerdict, params, quantityRounding, params.volumeThresholds());
    }

    /**
     * 第 12 步里“企业数换成区间”这一半，单独给出来：价格的格子只给有价企业数的区间，不给有价销量的合计（PV-52）；
     * 均价由价格聚合（T-M4-08）自己算。量指标的格子也可以用。
     *
     * @return 空：格子屏蔽，或者没有区间可给
     */
    public static Optional<ContributorBand> presentContributorBand(CellStats stats, Verdict finalVerdict,
                                                                   DisclosureParams params) {
        Objects.requireNonNull(stats, "聚合结果不能为空");
        Objects.requireNonNull(finalVerdict, "判定结果不能为空");
        Objects.requireNonNull(params, "门槛不能为空");
        CellThresholds thresholds = stats.measure().kind() == MeasureKind.PRICED_SALES
                ? params.priceThresholds() : params.volumeThresholds();
        if (!finalVerdict.disclosable() || !judgeAgainst(stats, thresholds).disclosable()) {
            return Optional.empty();
        }
        return params.bands().bandFor(stats.contributorCount(), thresholds.minContributors());
    }

    /**
     * 一个吨位的格子一次做完第 6、7、12 步。只适合不用合并、不用补充屏蔽的场合；
     * 引擎的正常流程要分步调，中间做它自己的第 8 至 11 步。
     */
    public static CellDisclosure disclose(CellContributions contributions, DisclosureParams params) {
        CellStats stats = aggregate(contributions);
        return present(stats, judge(stats, params), params);
    }

    /** 一个按数量计量的格子一次做完第 6、7、12 步。 */
    public static CellDisclosure disclose(CellContributions contributions, DisclosureParams params,
                                          RoundingRule quantityRounding) {
        CellStats stats = aggregate(contributions);
        return present(stats, judge(stats, params), params, quantityRounding);
    }

    private static CellDisclosure present(CellStats stats, Verdict finalVerdict, DisclosureParams params,
                                          RoundingRule rounding, CellThresholds thresholds) {
        Objects.requireNonNull(finalVerdict, "判定结果不能为空");
        if (stats.measure().kind() == MeasureKind.PRICED_SALES) {
            throw new IllegalArgumentException("有价销量的合计不披露，只能用 presentContributorBand 给有价企业数的区间");
        }
        if (!finalVerdict.disclosable() || !judgeAgainst(stats, thresholds).disclosable()) {
            return CellDisclosure.MASKED;
        }
        return new CellDisclosure.Shown(rounding.round(stats.total()),
                params.bands().bandFor(stats.contributorCount(), thresholds.minContributors()));
    }

    /** part 占 total 的比例是不是大于 percent%。total 大于零。用乘法比，不做除法，没有精度损失。 */
    private static boolean exceedsShare(BigDecimal part, BigDecimal total, int percent) {
        return part.multiply(HUNDRED).compareTo(total.multiply(BigDecimal.valueOf(percent))) > 0;
    }
}
