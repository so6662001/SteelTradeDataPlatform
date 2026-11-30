package com.sdp.masterdata.change;

import java.time.LocalDate;
import java.util.List;

/**
 * 一张变更单的影响评估。查看影响评估时按当时的主数据试做一遍得出来，提交时原样存进变更单，之后不再变
 * （复核的人看到的就是提交的人确认过的那一份；大类变更受影响的名单也在里面）。
 *
 * @param rows       逐项的变化：评估项、变更前、变更后、说明
 * @param history    历史数据怎么办
 * @param downstream 对下游的影响（字典接口）
 * @param version    版本怎么变
 * @param warnings   要提醒提交人和复核人的事
 * @param permission 大类变更的权限影响评估；不是大类变更的为 null
 * @param backfill   复核通过后会生成的待回补项；没有时是空的
 */
public record MasterChangeImpact(List<Row> rows, History history, String downstream, String version,
                                 List<String> warnings, Permission permission, List<BackfillPreview> backfill) {

    public MasterChangeImpact {
        rows = rows == null ? List.of() : List.copyOf(rows);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        backfill = backfill == null ? List.of() : List.copyOf(backfill);
    }

    /** 评估项的一行。 */
    public record Row(String item, String before, String after, String note) {
    }

    /** 历史数据怎么办。 */
    public record History(HistoryTreatment treatment, String detail) {
    }

    /**
     * 大类变更的权限影响评估（MD-32）。
     *
     * @param objects               受影响的对象各有多少
     * @param mills                 按自产品名迁移后各厂家的范围变化
     * @param summary               一句话的小结
     * @param losses                会失去范围的情况；不是空的就不能提交
     * @param categoryCodes         涉及的大类编码
     * @param noticeDays            公示期天数（评估时的参数值）
     * @param earliestEffectiveDate 按评估当天算，最早可以填的生效日期
     */
    public record Permission(List<AffectedObject> objects, List<MillScope> mills, String summary,
                             List<String> losses, List<String> categoryCodes, int noticeDays,
                             LocalDate earliestEffectiveDate) {

        public Permission {
            objects = objects == null ? List.of() : List.copyOf(objects);
            mills = mills == null ? List.of() : List.copyOf(mills);
            losses = losses == null ? List.of() : List.copyOf(losses);
            categoryCodes = categoryCodes == null ? List.of() : List.copyOf(categoryCodes);
        }
    }

    /** 受影响的一类对象：厂家、下游企业。 */
    public record AffectedObject(String object, int count, String unit, String change) {
    }

    /**
     * 一家厂家的范围变化。
     *
     * @param ownProducts 它在涉及的大类里登记的自产品名
     * @param before      现在的资格大类（编码）
     * @param after       生效后的资格大类（编码）
     * @param loss        会不会失去范围
     */
    public record MillScope(long enterpriseId, String name, List<String> ownProducts, List<String> before,
                            List<String> after, String note, boolean loss) {

        public MillScope {
            ownProducts = ownProducts == null ? List.of() : List.copyOf(ownProducts);
            before = before == null ? List.of() : List.copyOf(before);
            after = after == null ? List.of() : List.copyOf(after);
        }
    }

    /** 复核通过后会生成的一条待回补项。 */
    public record BackfillPreview(int opIndex, String changeType, long productId, String productName,
                                  String changeText, String targetSpec) {
    }
}
