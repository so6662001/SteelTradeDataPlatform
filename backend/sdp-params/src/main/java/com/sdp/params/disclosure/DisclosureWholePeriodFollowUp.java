package com.sdp.params.disclosure;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeFollowUp;
import com.sdp.params.ParamChangeImpact;
import com.sdp.params.ParamEffectiveStore;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * “品名以下查询的整周期”的全平台默认值改粗时，已单独设、并且比新默认值更细的大类随新默认值一起变粗
 * （业务方 2026-12-03 确认，OQ-351、OQ-410）。
 *
 * <ul>
 *   <li>提交默认值变更时：算出受影响的大类和各自“从哪一档变到哪一档”，随变更单存下。没有受影响的大类是一份空清单。</li>
 *   <li>默认值变更生效时（同一个事务里）：按那一刻各大类单独设的值重新算一遍，比新默认值更细的，
 *       把它单独设的值改成新默认值，给这个大类记一个新版本。提交以后才单独设得更细的大类也在里面，
 *       提交以后已经自己改粗了的不在里面；和提交时的清单不一样时，以这一刻实际改的为准，逐个大类记审计。</li>
 *   <li>变粗以后这些大类仍然是“单独设”，值是变粗后的那一档；默认值以后再改细，它们不跟着变细，
 *       要变细得另提这个大类的变更单（放宽类）。所以这里从不把大类改回“不单独设”。</li>
 * </ul>
 *
 * <p>还管一种晚到的情形：一个大类的变更在默认值改粗以前复核通过、在默认值改粗以后才到生效时间，
 * 它带着的单独设的值比现在的默认值细。它照常生效（不让生效的任务卡住），同一个事务里紧接着按同一条规则把
 * 单独设的值改成现在的默认值，多记一个版本。这样任何一个大类单独设的值都不会长期比默认值细；
 * 万一有（两条变更同时生效、互相看不到），实际执行的仍取两者里更粗的
 * （{@link DisclosureGranularity#executedWholePeriod}），不会出更细的数。
 *
 * <p>跟着改的版本不是哪一条大类变更生效得来的，变更单里没有它：版本表里它记的变更标识是带着它变粗的那一条变更
 * （默认值的变更，或者晚到的那条大类变更），大类原来的值留在上一个版本、那条大类变更单和审计里。
 */
public final class DisclosureWholePeriodFollowUp implements ParamChangeFollowUp {

    static final String DEFAULT_PARAM = PlatformParams.DISCLOSURE_WHOLE_PERIOD.code();

    private final DisclosureGranularityStore granularity;
    private final ParamEffectiveStore platform;
    private final ParamEffectiveStore rules;
    private final Supplier<AuditLogger> audit;
    private final UnaryOperator<String> categoryName;

    /**
     * @param platform     平台参数此刻生效的内容（读现在的默认值）
     * @param rules        规则型变更此刻生效的内容，要是外面包了 {@link GranularityRecordingStore} 的那一个：
     *                     往里写一版，现行表和版本表跟着写
     * @param audit        审计。用到的时候才取：装配这个组件时应用里的审计组件可能还没有登记；
     *                     真要带着大类变粗而取不到审计时出错，这条变更不生效（没有留痕的不做）
     * @param categoryName 大类编码到名称；查不到时返回编码本身
     */
    public DisclosureWholePeriodFollowUp(DisclosureGranularityStore granularity, ParamEffectiveStore platform,
            ParamEffectiveStore rules, Supplier<AuditLogger> audit, UnaryOperator<String> categoryName) {
        this.granularity = granularity;
        this.platform = platform;
        this.rules = rules;
        this.audit = audit;
        this.categoryName = categoryName;
    }

    @Override
    public boolean appliesTo(String paramType, String objectKey) {
        return defaultChange(paramType, objectKey) || DisclosureGranularityChangeType.CODE.equals(paramType);
    }

    private static boolean defaultChange(String paramType, String objectKey) {
        return PlatformParams.CHANGE_TYPE.equals(paramType) && DEFAULT_PARAM.equals(objectKey);
    }

    /** 只有默认值的变更有影响说明；大类自己的变更没有。 */
    @Override
    public ParamChangeImpact impactAtSubmit(String objectKey, String beforeValue, String afterValue) {
        if (!DEFAULT_PARAM.equals(objectKey)) {
            return null;
        }
        DisclosureWholePeriod newDefault = DisclosureWholePeriods.parse(afterValue);
        List<ParamChangeImpact.Item> items = new ArrayList<>();
        for (CategoryDisclosureGranularity row : granularity.findAll()) {
            if (row.granularity().wholePeriodFinerThan(newDefault)) {
                items.add(item(row.categoryCode(), row.granularity().wholePeriod(), newDefault));
            }
        }
        return new ParamChangeImpact(items);
    }

    @Override
    public ParamChangeImpact onActivated(ParamChange change, int versionNo, LocalDateTime now) {
        if (defaultChange(change.paramType(), change.objectKey())) {
            DisclosureWholePeriod newDefault = DisclosureWholePeriods.parse(change.afterValue());
            List<ParamChangeImpact.Item> items = new ArrayList<>();
            for (CategoryDisclosureGranularity row : granularity.findAll()) {
                if (row.granularity().wholePeriodFinerThan(newDefault)) {
                    items.add(coarsen(row.categoryCode(), row.granularity(), row.versionNo(), newDefault, change,
                            now, "随全平台默认值变粗"));
                }
            }
            return new ParamChangeImpact(items);
        }
        // 大类自己的变更：晚到的、单独设得比现在的默认值细的，照同一条规则变粗
        DisclosureGranularity activated = DisclosureGranularityCodec.parseStored(change.afterValue());
        DisclosureWholePeriod currentDefault = currentDefault();
        if (!activated.wholePeriodFinerThan(currentDefault)) {
            return null;
        }
        return new ParamChangeImpact(List.of(coarsen(change.objectKey(), activated, versionNo, currentDefault,
                change, now, "生效时单独设的整周期比全平台默认值细，按默认值变粗")));
    }

    /** 给这个大类记一个新版本：单独设的整周期改成 to，别的四项不动。 */
    private ParamChangeImpact.Item coarsen(String categoryCode, DisclosureGranularity current, int currentVersion,
            DisclosureWholePeriod to, ParamChange by, LocalDateTime now, String what) {
        DisclosureGranularity coarsened = new DisclosureGranularity(current.finestRegion(), current.finestTime(),
                current.specLevel(), current.subProductRegion(), to);
        // 版本号照参数中心记的往下排（和大类自己的变更生效时一样）；起步值的大类参数中心里没有记，从现行表的版本号排
        int next = Math.max(currentVersion, rules.find(DisclosureGranularityChangeType.CODE, categoryCode)
                .map(EffectiveContent::versionNo).orElse(0)) + 1;
        ParamChangeImpact.Item item = item(categoryCode, current.wholePeriod(), to);
        audit.get().run(AuditEvent.of(AuditAction.PARAM_CHANGE)
                .object(DisclosureGranularityChangeType.CODE, categoryCode)
                .refNo(by.changeNo())
                .summary(what + "：" + DisclosureGranularityChangeType.LABEL + "“" + item.objectName() + "”的整周期由"
                        + item.fromLabel() + "改成" + item.toLabel())
                .reason("带着它变粗的变更：" + by.changeNo())
                .before(AuditValues.builder()
                        .platformParam("content", DisclosureGranularityCodec.canonical(current))
                        .put("versionNo", next - 1).build())
                .after(AuditValues.builder()
                        .platformParam("content", DisclosureGranularityCodec.canonical(coarsened))
                        .put("versionNo", next).put("wholePeriodSet", true).build())
                .build(),
                operation -> rules.put(new EffectiveContent(DisclosureGranularityChangeType.CODE, categoryCode, next,
                        DisclosureGranularityCodec.canonical(coarsened), now, by.changeId()), now));
        return item;
    }

    private ParamChangeImpact.Item item(String categoryCode, DisclosureWholePeriod from, DisclosureWholePeriod to) {
        String name = categoryName.apply(categoryCode);
        return new ParamChangeImpact.Item(categoryCode, name == null ? categoryCode : name, from.name(),
                from.label(), to.name(), to.label());
    }

    /** 这一刻生效的默认值，现读（在生效的事务里，不走缓存）；从来没有改过的是登记的起步值。 */
    private DisclosureWholePeriod currentDefault() {
        String value = platform.find(PlatformParams.CHANGE_TYPE, DEFAULT_PARAM).map(EffectiveContent::value)
                .orElse(PlatformParams.DISCLOSURE_WHOLE_PERIOD.defaultValue());
        try {
            return DisclosureWholePeriods.parse(value);
        } catch (BizException e) {
            // 默认值读不懂就说不清该不该变粗：这条变更这一次不生效，下一轮再试
            throw new BizException(DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE, e.getMessage(), e);
        }
    }
}
