package com.sdp.disclosure;

import java.util.List;
import java.util.Objects;

/**
 * 判定要用的全部门槛。内核不读参数中心，由调用方（查询引擎）读好了传进来。
 *
 * <p>每个字段对应参数中心登记的一个参数（{@code PlatformParams}），类型就是参数快照取出来的类型，
 * 可以照着填。对应的参数编码在 {@link ParamCodes}：
 *
 * <pre>
 * ParamSnapshot s = paramReader.snapshot();
 * DisclosureParams params = new DisclosureParams(
 *         s.intValue(PlatformParams.DISCLOSURE_N_MIN),
 *         s.intValue(PlatformParams.DISCLOSURE_K),
 *         s.intValue(PlatformParams.DISCLOSURE_DOMINANCE_1),
 *         s.intValue(PlatformParams.DISCLOSURE_DOMINANCE_2),
 *         s.choice(PlatformParams.DISCLOSURE_TONNAGE_ROUNDING),
 *         s.intList(PlatformParams.DISCLOSURE_CONTRIBUTOR_BANDS),
 *         s.intValue(PlatformParams.PRICE_K),
 *         s.intValue(PlatformParams.PRICE_DOMINANCE_1),
 *         s.intValue(PlatformParams.PRICE_DOMINANCE_2));
 * </pre>
 *
 * <p>这里没有默认值：门槛只能来自参数中心。取值讲不通时（k 小于 2、k 大于 N_min、k_价小于 k、
 * 优势度 1 大于优势度 2 等）直接报错，不出任何结果；取值范围本身由参数中心管。
 *
 * @param nMin                   最小数据池企业数 N_min；在池企业总数和各资格大类的品类有效池都用它
 * @param k                      单元格最小贡献企业数
 * @param dominance1Percent      优势度 1：最大一家占比上限，百分数的整数
 * @param dominance2Percent      优势度 2：前两家合计占比上限，百分数的整数
 * @param tonnageRounding        吨位修约：取整到几吨，参数中心里是选项的编码 "1"、"10"、"100"
 * @param contributorBands       企业数展示区间：各区间的下界，从小到大
 * @param kPrice                 价格单元格最小有价企业数 k_价，不得低于 k
 * @param priceDominance1Percent 价格优势度 1，按有价销量算
 * @param priceDominance2Percent 价格优势度 2，按有价销量算
 */
public record DisclosureParams(int nMin, int k, int dominance1Percent, int dominance2Percent,
                               String tonnageRounding, List<Integer> contributorBands,
                               int kPrice, int priceDominance1Percent, int priceDominance2Percent) {

    /** 各字段在参数中心的编码，和 sdp-common 的 {@code PlatformParams} 一一对应。 */
    public static final class ParamCodes {
        public static final String N_MIN = "disclosure.nMin";
        public static final String K = "disclosure.k";
        public static final String DOMINANCE_1 = "disclosure.dominance1";
        public static final String DOMINANCE_2 = "disclosure.dominance2";
        public static final String TONNAGE_ROUNDING = "disclosure.tonnageRounding";
        public static final String CONTRIBUTOR_BANDS = "disclosure.contributorBands";
        public static final String K_PRICE = "price.kPrice";
        public static final String PRICE_DOMINANCE_1 = "price.dominance1";
        public static final String PRICE_DOMINANCE_2 = "price.dominance2";

        private ParamCodes() {
        }
    }

    public DisclosureParams {
        Objects.requireNonNull(tonnageRounding, "吨位修约不能为空");
        Objects.requireNonNull(contributorBands, "企业数展示区间不能为空");
        contributorBands = List.copyOf(contributorBands);
        if (nMin < 1) {
            throw new IllegalArgumentException("最小数据池企业数要大于零");
        }
        if (k > nMin) {
            throw new IllegalArgumentException("k 不能大于最小数据池企业数 N_min");
        }
        if (kPrice < k) {
            throw new IllegalArgumentException("价格的最小有价企业数 k_价不能低于 k");
        }
        // 下面四项各自的合法性由它们的构造方法检查，这里建一遍是为了取值讲不通时当场报错
        new CellThresholds(k, dominance1Percent, dominance2Percent);
        new CellThresholds(kPrice, priceDominance1Percent, priceDominance2Percent);
        tonnageRule(tonnageRounding);
        ContributorBands.of(contributorBands);
    }

    /** 量指标（销量、库存量）的门槛：k 和两个优势度。 */
    public CellThresholds volumeThresholds() {
        return new CellThresholds(k, dominance1Percent, dominance2Percent);
    }

    /** 价格的门槛：k_价和两个价格优势度。 */
    public CellThresholds priceThresholds() {
        return new CellThresholds(kPrice, priceDominance1Percent, priceDominance2Percent);
    }

    /** 吨位的取整规则。 */
    public RoundingRule tonnageRoundingRule() {
        return tonnageRule(tonnageRounding);
    }

    /** 企业数的展示区间表。 */
    public ContributorBands bands() {
        return ContributorBands.of(contributorBands);
    }

    private static RoundingRule tonnageRule(String tonnageRounding) {
        RoundingRule rule = RoundingRule.ofStep(tonnageRounding);
        if (rule.step().stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("吨位修约要取整到整数吨");
        }
        return rule;
    }
}
