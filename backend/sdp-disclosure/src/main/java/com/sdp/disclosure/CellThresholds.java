package com.sdp.disclosure;

/**
 * 一个格子要过的门槛：最少企业数和两个优势度。
 *
 * <p>量指标用 k 和两个优势度，价格用 k_价和两个价格优势度，都从 {@link DisclosureParams} 取；
 * 归一回补（PV-134，T-M4-10）用“最小回补批量”和两个优势度时，自己按这个结构填。
 *
 * <p>这里只拦讲不通的取值，取值范围由参数中心管。最少企业数不接受小于 2 的值：
 * 那等于允许单家企业的数据露出去〔自行决定：从严〕。
 *
 * @param minContributors   最少贡献企业数；贡献企业数不少于它才过
 * @param dominance1Percent 最大一家占比的上限，百分数的整数（50 就是 50%）；占比不超过它才过
 * @param dominance2Percent 前两家合计占比的上限，百分数的整数；占比不超过它才过
 */
public record CellThresholds(int minContributors, int dominance1Percent, int dominance2Percent) {

    public CellThresholds {
        if (minContributors < 2) {
            throw new IllegalArgumentException("最少贡献企业数不能小于 2");
        }
        if (dominance1Percent < 1 || dominance1Percent > 100 || dominance2Percent < 1 || dominance2Percent > 100) {
            throw new IllegalArgumentException("优势度要在 1 到 100 之间（百分数）");
        }
        if (dominance1Percent > dominance2Percent) {
            throw new IllegalArgumentException("最大一家的占比上限不能大于前两家合计的占比上限");
        }
    }
}
