package com.sdp.disclosure;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 两级聚合第二级的结果：判定要用的四个量（需求文档 13.6 第 2 条）。
 *
 * <p>这四个量是精确值，只在聚合引擎内部和预聚合的存储里用：不放进给上游的任何响应、导出、日志、审计。
 * 给上游看的只能是 {@link DisclosureKernel#present} 给出的结果。
 *
 * <p>没有“把两份合成一份”的方法：贡献企业数、最大值、前两大之和都不能相加，合并以后的格子必须回到
 * {@link CellContributions#combine} 重新聚合。
 *
 * <p>有负数贡献（退货冲红）时，最大值和前两大之和按绝对值取，合计仍是带符号的净额。
 *
 * @param measure          度量
 * @param total            合计：各企业净额之和
 * @param contributorCount 贡献企业数：净额不为零的企业数
 * @param top1             最大值：各企业净额的绝对值里最大的一个；没有数据时为 0
 * @param top2Sum          前两大之和：绝对值最大的两个之和；只有一家时等于最大值
 */
public record CellStats(Measure measure, BigDecimal total, int contributorCount, BigDecimal top1, BigDecimal top2Sum) {

    public CellStats {
        Objects.requireNonNull(measure, "度量不能为空");
        Objects.requireNonNull(total, "合计不能为空");
        Objects.requireNonNull(top1, "最大值不能为空");
        Objects.requireNonNull(top2Sum, "前两大之和不能为空");
        if (contributorCount < 0) {
            throw new IllegalArgumentException("贡献企业数不能是负数");
        }
        if (top1.signum() < 0 || top2Sum.signum() < 0) {
            throw new IllegalArgumentException("最大值、前两大之和按绝对值取，不能是负数");
        }
        if (contributorCount == 0) {
            if (total.signum() != 0 || top1.signum() != 0 || top2Sum.signum() != 0) {
                throw new IllegalArgumentException("没有贡献企业时四个量都应当是零");
            }
        } else {
            if (top1.signum() == 0) {
                throw new IllegalArgumentException("有贡献企业时最大值不能是零");
            }
            BigDecimal second = top2Sum.subtract(top1);
            if (contributorCount == 1) {
                if (second.signum() != 0 || total.abs().compareTo(top1) != 0) {
                    throw new IllegalArgumentException("只有一家贡献企业时，合计、最大值、前两大之和应当一致");
                }
            } else {
                if (second.signum() <= 0 || second.compareTo(top1) > 0) {
                    throw new IllegalArgumentException("前两大之和与最大值对不上");
                }
                BigDecimal upperBound = top2Sum.add(second.multiply(BigDecimal.valueOf(contributorCount - 2L)));
                if (total.abs().compareTo(upperBound) > 0) {
                    throw new IllegalArgumentException("合计超出了贡献企业数、最大值、前两大之和所允许的范围");
                }
            }
        }
    }

    /** 没有任何一家企业有非零数据。 */
    public boolean hasNoData() {
        return contributorCount == 0;
    }

    /** 精确值不进日志。 */
    @Override
    public String toString() {
        return "CellStats[" + measure + "，数值已隐去]";
    }
}
