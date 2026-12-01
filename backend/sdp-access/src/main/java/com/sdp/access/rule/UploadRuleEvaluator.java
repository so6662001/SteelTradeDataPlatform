package com.sdp.access.rule;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 拿一份规则判一行数据上传不上传。纯函数，不连库。ERP 端照开放接口返回的规则做同样的判断，结果要一样（US-S02 第 3 条）。
 *
 * <p>一个条件对一行有四种结果：
 * <ul>
 *   <li>符合、不符合：行上有这个维度的值，比得出来；</li>
 *   <li>不适用：这个条件管不到这一行。规格类的条件只对对应模板的品名生效（厚度范围只管板材），单笔吨位只管钢材，
 *       单笔数量只管非钢材；销售按日汇总上传时，单笔吨位、单笔数量只能在 ERP 端执行（DN-83），平台这一头一律不适用；</li>
 *   <li>判断不了：这个条件本来管得到，但行上没有这个维度的值（选填的流向地、客户类型没传；品名、材质、品牌、仓库所在地还没对上标准值）。</li>
 * </ul>
 *
 * <p>一行留不留：命中任何一个“排除”条件就过滤（排除优先，DN-22）；有一个“只上传”条件不符合也过滤；其余的留下。
 * 不适用和判断不了的条件都不让这一行被过滤：判断不了的照原型的说法“以 ERP 端过滤为准”，平台不拿猜的结果丢数据，
 * 但会把这样的行数出来（{@link Verdict#undetermined()}），等对上标准值以后可以再判一次〔自行决定，见待确认问题〕。
 */
public final class UploadRuleEvaluator {

    private UploadRuleEvaluator() {
    }

    /** 一个条件对一行的结果。 */
    public enum Match {
        MATCH,
        NO_MATCH,
        NOT_APPLICABLE,
        UNKNOWN
    }

    /**
     * 一行的判定结果。
     *
     * @param kept         留下（上传）还是过滤
     * @param undetermined 留下了，但有条件判断不了
     */
    public record Verdict(boolean kept, boolean undetermined) {
    }

    /**
     * @param dailySummary 这一行是不是销售日汇总记录（来源系统按日汇总上传）；行级销售、库存快照都是 false
     */
    public static Verdict evaluate(List<UploadRuleCondition> conditions, UploadRuleRow row, boolean dailySummary) {
        boolean undetermined = false;
        for (UploadRuleCondition each : conditions) {
            Match match = match(each, row, dailySummary);
            if (each.mode() == UploadRuleMode.EXCLUDE && match == Match.MATCH) {
                return new Verdict(false, false);
            }
            if (each.mode() == UploadRuleMode.INCLUDE && match == Match.NO_MATCH) {
                return new Verdict(false, false);
            }
            undetermined |= match == Match.UNKNOWN;
        }
        return new Verdict(true, undetermined);
    }

    /** 一个条件对一行的结果。 */
    public static Match match(UploadRuleCondition condition, UploadRuleRow row, boolean dailySummary) {
        UploadRuleDim dim = condition.dim();
        if (dailySummary && dim.erpOnlyInDailySummary()) {
            return Match.NOT_APPLICABLE;
        }
        return switch (dim) {
            case CATEGORY -> in(condition, row.categoryCode());
            case PRODUCT -> in(condition, row.productCode());
            case MATERIAL -> in(condition, row.materialCode());
            case MILL -> in(condition, row.millCode());
            case WAREHOUSE -> in(condition, row.warehouseCode());
            case CUSTOMER_TYPE -> in(condition, row.customerType());
            case MEASURE_TYPE -> in(condition, row.measureType());
            case WAREHOUSE_REGION -> inRegion(condition, row.warehouseRegionCode());
            case DEST_REGION -> inRegion(condition, row.destRegionCode());
            case BIZ_DATE_FROM -> row.bizDate() == null ? Match.UNKNOWN
                    : of(!row.bizDate().isBefore(LocalDate.parse(condition.values().get(0))));
            case LINE_WEIGHT -> {
                if (UploadRuleDim.MEASURE_QUANTITY.equals(row.measureType())) {
                    yield Match.NOT_APPLICABLE;
                }
                yield threshold(condition, row.weight());
            }
            case LINE_QUANTITY -> {
                if (UploadRuleDim.MEASURE_TONNAGE.equals(row.measureType())) {
                    yield Match.NOT_APPLICABLE;
                }
                yield row.measureType() == null ? Match.UNKNOWN : threshold(condition, row.quantity());
            }
            case DIAMETER, THICKNESS, WIDTH, WALL_THICKNESS, NEG_TOLERANCE_PCT, UNIT_WEIGHT_KG ->
                    range(condition, row);
        };
    }

    private static Match in(UploadRuleCondition condition, String value) {
        if (value == null || value.isBlank()) {
            return Match.UNKNOWN;
        }
        return of(condition.values().contains(value.strip()));
    }

    /**
     * 行政区划代码按上下级比：规则里选的是省或市，行上的地区是它或者在它下面都算符合。6 位代码的上下级看前缀：
     * 省级是前 2 位加 0000，地级是前 4 位加 00。
     */
    private static Match inRegion(UploadRuleCondition condition, String regionCode) {
        if (regionCode == null || !regionCode.strip().matches("[0-9]{6}")) {
            return Match.UNKNOWN;
        }
        String code = regionCode.strip();
        for (String value : condition.values()) {
            String prefix = value.endsWith("0000") ? value.substring(0, 2)
                    : value.endsWith("00") ? value.substring(0, 4) : value;
            if (code.startsWith(prefix)) {
                return Match.MATCH;
            }
        }
        return Match.NO_MATCH;
    }

    private static Match threshold(UploadRuleCondition condition, BigDecimal actual) {
        if (actual == null) {
            return Match.UNKNOWN;
        }
        int compared = actual.compareTo(new BigDecimal(condition.values().get(0)));
        return of(condition.op() == UploadRuleOp.GT ? compared > 0 : compared < 0);
    }

    private static Match range(UploadRuleCondition condition, UploadRuleRow row) {
        UploadRuleDim dim = condition.dim();
        if (row.template() != null && !row.template().equals(dim.template())) {
            return Match.NOT_APPLICABLE;
        }
        if (row.template() != null && dim.secondDim() != null && row.secondDim() != null
                && !row.secondDim().equals(dim.secondDim())) {
            return Match.NOT_APPLICABLE;
        }
        BigDecimal actual = row.specValues().get(dim);
        if (actual == null) {
            return Match.UNKNOWN;
        }
        boolean inside = actual.compareTo(new BigDecimal(condition.values().get(0))) >= 0
                && actual.compareTo(new BigDecimal(condition.values().get(1))) < 0;
        return of(inside);
    }

    private static Match of(boolean matched) {
        return matched ? Match.MATCH : Match.NO_MATCH;
    }
}
