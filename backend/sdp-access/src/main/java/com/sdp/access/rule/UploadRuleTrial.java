package com.sdp.access.rule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 一次试算的结果（US-D12）。只给这家企业自己看。
 *
 * <p>“算出来是 0”和“现在算不了”分得清：{@link ImpactPart#available()}、{@link NoDataPart#available()} 为 false 时
 * 后面的数都没有（null），原因写在 unavailableReason 里；为 true 时数才有意义，0 就是 0。
 *
 * @param added     草稿相对现在执行的版本多出来的条件
 * @param removed   草稿相对现在执行的版本少了的条件。少了条件会放宽上传范围：原先被过滤的数据平台没有留存，
 *                  试算算不出会多上传多少
 * @param trialedAt 这次试算的时间
 */
public record UploadRuleTrial(UploadRuleDataType dataType, List<UploadRuleCondition> conditions,
                              List<UploadRuleCondition> added, List<UploadRuleCondition> removed, ImpactPart impact,
                              NoDataPart noData, LocalDateTime trialedAt) {

    /** 试算现在算不了的原因：已上传数据的来源还没有接上。 */
    public static final String REASON_NO_SOURCE = "NO_DATA_SOURCE";

    /**
     * 按新规则，近几日已上传的数据里有多少不再上传（DN-24、DN-114）。
     *
     * @param available         算出来没有
     * @param unavailableReason 算不了的原因；算出来了为 null
     * @param lookbackDays      回看几天（平台参数“规则试算的回看天数”）
     * @param from              回看的第一天
     * @param to                回看的最后一天（昨天）
     * @param numbers           算出来的数；算不了为 null
     */
    public record ImpactPart(boolean available, String unavailableReason, int lookbackDays, LocalDate from,
                             LocalDate to, UploadRuleTrialSource.Impact numbers) {
    }

    /**
     * 按新规则，近期有多少天没有可报送的数据（DN-119）。
     *
     * @param hidden            这家企业已经标记无库存经营，不显示这一项（这时别的字段都没有意义）
     * @param available         算出来没有
     * @param unavailableReason 算不了的原因；算出来了或者不显示时为 null
     * @param windowDays        估算窗口是几个自然日
     * @param numbers           算出来的数；算不了或者不显示时为 null
     */
    public record NoDataPart(boolean hidden, boolean available, String unavailableReason, int windowDays,
                             LocalDate from, LocalDate to, UploadRuleTrialSource.NoDataDays numbers) {
    }
}
