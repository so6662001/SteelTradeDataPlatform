package com.sdp.access.rule;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 试算要用的已上传数据从哪里来（DN-24、DN-114、DN-119）。
 *
 * <p>已上传的销售、库存在明细库里，这个模块读不到（下游业务服务也不直接读明细的大表去现算），由以后做出上传和每日汇总的任务
 * 提供实现：拿这家企业近期已上传的数据，逐行用 {@link UploadRuleEvaluator} 按给的条件判一遍，数出下面这些数。
 * 应用里没有实现时用默认的 {@link #NONE}：两个方法都回答“现在没有来源”，试算的结果里写明“现在算不了”，不拿 0 充数。
 *
 * <p>实现要守的规矩：只读这一家企业的数据；吨位和数量分开数，不同的数量单位分开数（DN-114）；结果只给这家企业自己看。
 */
public interface UploadRuleTrialSource {

    /** 没有实现时的回答：现在没有来源。 */
    UploadRuleTrialSource NONE = new UploadRuleTrialSource() {
        @Override
        public Optional<Impact> impact(long enterpriseId, UploadRuleDataType dataType,
                List<UploadRuleCondition> proposed, LocalDate from, LocalDate to) {
            return Optional.empty();
        }

        @Override
        public Optional<NoDataDays> noDataDays(long enterpriseId, List<UploadRuleCondition> salesRule,
                List<UploadRuleCondition> inventoryRule, LocalDate from, LocalDate to) {
            return Optional.empty();
        }
    };

    /**
     * 一个钢材品名（按吨位）在这段日子里的情况。
     *
     * @param uploadedRows 已上传的条数
     * @param uploadedTons 已上传的吨位；库存是日均库存
     * @param droppedRows  按新规则不再上传的条数
     * @param droppedTons  按新规则不再上传的吨位
     */
    public record SteelItem(String categoryName, String productName, long uploadedRows, BigDecimal uploadedTons,
                            long droppedRows, BigDecimal droppedTons) {
    }

    /**
     * 一个非钢材品名（按数量）在这段日子里的情况。数量按这个品名的标准数量单位，不同单位之间不合计。
     */
    public record QuantityItem(String categoryName, String productName, String unit, long uploadedRows,
                               BigDecimal uploadedQuantity, long droppedRows, BigDecimal droppedQuantity) {
    }

    /** 按新规则，这段日子里已上传的数据有多少不再上传。钢材和非钢材分列。 */
    public record Impact(List<SteelItem> steel, List<QuantityItem> nonSteel) {

        public Impact {
            steel = List.copyOf(steel);
            nonSteel = List.copyOf(nonSteel);
        }
    }

    /**
     * 按新规则，这段日子里有多少天没有可报送的数据。
     *
     * @param salesDays     没有可报送的销售数据的天数
     * @param inventoryDays 没有可报送的库存快照的天数
     * @param bothDays      两者都没有的天数（只有这样的日子才是缺报）
     * @param dueDays       这段日子里的应报送日有几天
     * @param bothDueDays   两者都没有的日子里有几天是应报送日
     */
    public record NoDataDays(int salesDays, int inventoryDays, int bothDays, int dueDays, int bothDueDays) {
    }

    /**
     * @param proposed 要试算的条件（已经整理过）
     * @param from     回看的第一天（含）
     * @param to       回看的最后一天（含）
     * @return 现在算不了时为空
     */
    Optional<Impact> impact(long enterpriseId, UploadRuleDataType dataType, List<UploadRuleCondition> proposed,
            LocalDate from, LocalDate to);

    /**
     * @param salesRule     销售数据按哪份条件算（正在试算销售规则时是草稿，否则是现在执行的那份）
     * @param inventoryRule 库存数据按哪份条件算
     * @return 现在算不了时为空
     */
    Optional<NoDataDays> noDataDays(long enterpriseId, List<UploadRuleCondition> salesRule,
            List<UploadRuleCondition> inventoryRule, LocalDate from, LocalDate to);
}
