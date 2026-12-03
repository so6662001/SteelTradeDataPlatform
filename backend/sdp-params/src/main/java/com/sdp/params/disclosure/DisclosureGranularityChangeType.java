package com.sdp.params.disclosure;

import com.sdp.common.auth.Feature;
import com.sdp.common.error.BizException;
import com.sdp.common.params.ChangeAccess;
import com.sdp.common.params.ChangeCheck;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * 分品类披露粒度：按大类的一张配置表，登记成规则型变更（PRD 08 第 7.1 节“分品类的最细地区、时间、规格层级”
 * “品名以下查询的整周期”；PG-O11 的“分品类披露粒度”）。一个大类是一个对象，对象键是大类编码，各自留版本、
 * 各自同时只能有一条在途的变更。登记成组件以后，提交、复核、到时间生效、历史版本、审计、公告都由参数中心给出，
 * 这里只管内容对不对、和大类的情况对不对得上。
 *
 * <p>和披露参数一样的规矩（PRD 08 第 7.1 节“修改须双人复核，生效前公告并通知全部下游”）：归权限矩阵的“防反推参数”一行，
 * 须复核，要公告；有任何一项变细的算放宽，至少提前 {@link PlatformParams#LOOSEN_ANNOUNCE_MIN_DAYS} 天公告，
 * 只变粗的算收紧，默认也提前 7 天，可以关闭（关闭要填原因；这几条由参数中心统一管）。
 *
 * <p>2026-12 加的两条（T-M4-24、T-M4-25）：
 * <ul>
 *   <li>品名以下可组合的地区只能是全国，带省、地级市的拒绝（3980）。这里没有放开它的配置项。</li>
 *   <li>整周期可以不单独设，跟全平台默认值（平台参数 disclosure.wholePeriod）；单独设的不得比默认值更细（3981）。
 *       单独设照样走这个类型的流程：另一人复核，实际执行的整周期变细按放宽类，否则按收紧类
 *       （业务方 2026-12-03 确认，OQ-350）。默认值改粗的变更生效时，单独设得更细的大类随它变粗、仍算单独设，
 *       默认值再改细它们不跟（OQ-351、OQ-410；{@link DisclosureWholePeriodFollowUp}）。</li>
 * </ul>
 */
public final class DisclosureGranularityChangeType implements ReviewableChangeType {

    public static final String CODE = "DISCLOSURE_GRANULARITY";
    public static final String LABEL = "分品类披露粒度";

    static final ChangeAccess ACCESS = ChangeAccess.of(Feature.OP_PRIVACY_PARAMS);
    /** 大类名称在本进程里记多久。只用在列表里显示名称、判断对象在不在；提交和复核时的检查都现查。 */
    private static final Duration NAMES_TTL = Duration.ofSeconds(5);

    private final DisclosureCategoryLookup categories;
    private final DisclosureGranularityStore store;
    private final ParamReader params;
    private final LongSupplier nanoTime;

    private volatile Names names;

    private record Names(Map<String, String> byCode, long loadedNanos) {
    }

    public DisclosureGranularityChangeType(DisclosureCategoryLookup categories, DisclosureGranularityStore store,
            ParamReader params) {
        this(categories, store, params, System::nanoTime);
    }

    /** nanoTime 可以换，只是为了测试时不用真的等。 */
    DisclosureGranularityChangeType(DisclosureCategoryLookup categories, DisclosureGranularityStore store,
            ParamReader params, LongSupplier nanoTime) {
        this.categories = categories;
        this.store = store;
        this.params = params;
        this.nanoTime = nanoTime;
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public String label() {
        return LABEL;
    }

    @Override
    public String numberPrefix() {
        return "DSG";
    }

    @Override
    public ChangeAccess access(String objectKey) {
        if (!names(objectKey).containsKey(objectKey)) {
            throw new BizException(ParamErrorCode.UNKNOWN_OBJECT);
        }
        return ACCESS;
    }

    /** 各个大类都归同一项功能管，不用逐个大类去查。 */
    @Override
    public Set<ChangeAccess> accesses() {
        return Set.of(ACCESS);
    }

    @Override
    public List<String> objectKeys() {
        return List.copyOf(names(null).keySet());
    }

    @Override
    public String objectName(String objectKey) {
        String name = names(objectKey).get(objectKey);
        return name == null ? objectKey : name;
    }

    @Override
    public String normalize(String objectKey, String rawValue) {
        return DisclosureGranularityCodec.canonical(DisclosureGranularityCodec.parse(rawValue));
    }

    /** 以前的内容里可能有省、地级市，照样说得出来。 */
    @Override
    public String describe(String objectKey, String value) {
        try {
            return DisclosureGranularityCodec.parseStored(value).describe();
        } catch (BizException e) {
            return value;
        }
    }

    /** 从来没有生效过变更时，是这个大类的起步值（版本表里的 0 版）；表里没有这个大类的，是最粗的那一组。 */
    @Override
    public Optional<String> defaultValue(String objectKey) {
        DisclosureGranularity initial = DisclosureGranularityHistory.guarded(() -> store.version(objectKey, 0))
                .map(CategoryDisclosureGranularity::granularity).orElse(DisclosureGranularity.FALLBACK);
        return Optional.of(DisclosureGranularityCodec.canonical(initial));
    }

    /**
     * 有任何一项变细就算放宽（哪怕别的项同时变粗了）；一项都没有变细的是收紧。
     * 整周期比的是在现在的全平台默认值下各自实际执行的值：例如默认值是旬，把单独设的月改成不单独设，
     * 实际执行的从月变成旬，是放宽；默认值是月时同样的改动实际执行的没有变，不算放宽。
     */
    @Override
    public ChangeDirection direction(String objectKey, String before, String after) {
        if (before == null) {
            return ChangeDirection.ADJUST;
        }
        try {
            DisclosureWholePeriod defaultWholePeriod = DisclosureGlobalGrains.wholePeriod(params.fresh());
            return DisclosureGranularityCodec.parseStored(after)
                    .finerThan(DisclosureGranularityCodec.parseStored(before), defaultWholePeriod)
                            ? ChangeDirection.LOOSEN : ChangeDirection.TIGHTEN;
        } catch (BizException e) {
            // 原来的内容读不懂、或者默认值读不到，说不清方向，按要提前公告的那一类对待
            return ChangeDirection.ADJUST;
        }
    }

    @Override
    public boolean announces(String objectKey) {
        return true;
    }

    /** 只有明确是收紧的变更可以不提前；放宽的、说不清方向的至少提前 7 天，和披露参数一样。 */
    @Override
    public int minAnnounceDays(String objectKey, ChangeDirection direction) {
        return direction == ChangeDirection.TIGHTEN ? 0 : PlatformParams.LOOSEN_ANNOUNCE_MIN_DAYS;
    }

    /**
     * 和大类现在的情况、全平台参数对不对得上。提交和复核时各查一次，都是现查：
     * 大类要存在而且启用；品名以下可组合的地区只能是全国（3980，在读内容时查）；
     * 规格层级不超出大类现在的标准化深度（PV-63）；最细地区、时间不比全平台参数更细；
     * 单独设的整周期不比全平台默认值更细（3981）。默认值按这一刻已经生效的算，待生效的默认值变更不算：
     * 默认值以后改粗了，比它细的大类在默认值生效的同一个事务里随它变粗（{@link DisclosureWholePeriodFollowUp}），
     * 不靠这里拦；那之前实际执行的也一直取两者里更粗的（{@link DisclosureGranularity#executedWholePeriod}）。
     */
    @Override
    public void check(ChangeCheck check) {
        DisclosureCategory category = categories.find(check.objectKey())
                .orElseThrow(() -> new BizException(DisclosureParamErrorCode.CATEGORY_NOT_FOUND));
        if (!category.enabled()) {
            throw new BizException(DisclosureParamErrorCode.CATEGORY_DISABLED);
        }
        DisclosureGranularity granularity = DisclosureGranularityCodec.parse(check.newValue());
        if (granularity.specLevel().depth() > category.maxSpecDepth()) {
            throw new BizException(DisclosureParamErrorCode.SPEC_LEVEL_BEYOND_DEPTH,
                    "规格层级不能超出这个大类的标准化深度：这个大类现在最细到"
                            + DisclosureDepths.name(category.maxSpecDepth()));
        }
        ParamSnapshot global = params.fresh();
        if (granularity.finestRegion().finerThan(DisclosureGlobalGrains.region(global))) {
            throw new BizException(DisclosureParamErrorCode.FINER_THAN_GLOBAL,
                    "最细地区粒度不能比全平台的最细地区粒度更细");
        }
        if (granularity.finestTime().finerThan(DisclosureGlobalGrains.time(global))) {
            throw new BizException(DisclosureParamErrorCode.FINER_THAN_GLOBAL,
                    "最细时间粒度不能比全平台的最细时间粒度更细");
        }
        DisclosureWholePeriod defaultWholePeriod = DisclosureGlobalGrains.wholePeriod(global);
        if (granularity.wholePeriodFinerThan(defaultWholePeriod)) {
            throw new BizException(DisclosureRuleErrorCode.WHOLE_PERIOD_FINER_THAN_DEFAULT,
                    "单独设的整周期不能比全平台默认值更细：现在的默认值是" + defaultWholePeriod.label()
                            + "，可以不单独设，或者设得和默认值一样、比默认值更粗");
        }
    }

    /** 大类编码到名称。要找的编码不在记着的那一份里时现查一次：刚建的大类马上认得。 */
    private Map<String, String> names(String wanted) {
        Names current = names;
        if (current != null && nanoTime.getAsLong() - current.loadedNanos() < NAMES_TTL.toNanos()
                && (wanted == null || current.byCode().containsKey(wanted))) {
            return current.byCode();
        }
        long startedNanos = nanoTime.getAsLong();
        Map<String, String> byCode = new LinkedHashMap<>();
        for (DisclosureCategory category : categories.all()) {
            byCode.put(category.code(), category.name());
        }
        names = new Names(Map.copyOf(byCode), startedNanos);
        return byCode;
    }
}
