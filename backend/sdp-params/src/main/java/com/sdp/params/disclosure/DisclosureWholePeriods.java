package com.sdp.params.disclosure;

import com.sdp.common.error.BizException;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * “品名以下查询的整周期”两层取值的说明：一个大类实际执行的是按哪一条定的；全平台默认值要是改成另一档，
 * 各大类实际执行的会怎么变（给提交、复核默认值变更的人看的影响说明）。只算不写，算的依据都是读取入口的那一份快照，
 * 和查询时判断用的是同一套算法（{@link DisclosureGranularity#cappedBy}），不另写一套比较。
 */
public final class DisclosureWholePeriods {

    private DisclosureWholePeriods() {
    }

    /** 一个大类实际执行的整周期是按哪一条定的。 */
    public enum Basis {
        /** 没有单独设，跟全平台默认值。 */
        DEFAULT,
        /** 单独设了，和默认值一样粗或者更粗，按单独设的。 */
        OWN,
        /** 单独设了，但比默认值更细（默认值后来改粗了），按默认值执行；单独设的记录没有改。 */
        DEFAULT_OVER_OWN,
        /** 品名一级实际执行的最细时间粒度比上面两个都粗（例如到月），整周期不能比它细，按它执行。 */
        FINEST_TIME
    }

    /**
     * 默认值改成 candidate 以后一个大类的变化。
     *
     * @param categoryCode 大类编码
     * @param own          这个大类单独设的整周期；没有单独设为空
     * @param before       现在实际执行的
     * @param after        默认值改了以后实际执行的
     * @param overridden   单独设的比新默认值更细，改了以后按新默认值执行（单独设的记录不改不删）
     */
    public record ImpactRow(String categoryCode, DisclosureWholePeriod own, DisclosureWholePeriod before,
            DisclosureWholePeriod after, boolean overridden) {

        /** 实际执行的变了。 */
        public boolean changed() {
            return before != after;
        }

        /** 实际执行的变细了（放宽）。 */
        public boolean finer() {
            return after.finerThan(before);
        }
    }

    /** 这个大类在这份快照里实际执行的整周期是按哪一条定的。 */
    public static Basis basis(DisclosureGranularitySnapshot snapshot, String categoryCode) {
        DisclosureGranularity configured = snapshot.configured(categoryCode).granularity();
        DisclosureWholePeriod defaultValue = snapshot.defaultWholePeriod();
        DisclosureWholePeriod executed = snapshot.effective(categoryCode).wholePeriod();
        DisclosureWholePeriod own = configured.wholePeriod();
        DisclosureWholePeriod byDefaultAndOwn = own == null ? defaultValue : defaultValue.coarser(own);
        if (executed != byDefaultAndOwn) {
            return Basis.FINEST_TIME;
        }
        if (own == null) {
            return Basis.DEFAULT;
        }
        return own.finerThan(defaultValue) ? Basis.DEFAULT_OVER_OWN : Basis.OWN;
    }

    /**
     * 全平台默认值改成 candidate 以后，这些大类实际执行的整周期各是多少。全平台的最细地区、时间粒度按快照里的不变。
     *
     * @param categoryCodes 要看的大类；快照里没有配置的大类按最粗的一组（不单独设）
     */
    public static List<ImpactRow> impact(DisclosureGranularitySnapshot snapshot, Collection<String> categoryCodes,
            DisclosureWholePeriod candidate) {
        List<ImpactRow> rows = new ArrayList<>();
        for (String categoryCode : categoryCodes) {
            CategoryDisclosureGranularity configured = snapshot.configured(categoryCode);
            DisclosureGranularity granularity = configured.granularity();
            DisclosureWholePeriod after = granularity
                    .cappedBy(snapshot.globalRegion(), snapshot.globalTime(), candidate).wholePeriod();
            rows.add(new ImpactRow(categoryCode, granularity.wholePeriod(),
                    snapshot.effective(categoryCode).wholePeriod(), after,
                    granularity.wholePeriodFinerThan(candidate)));
        }
        return rows;
    }

    /**
     * 把接口上收到的整周期写法换成取值。
     *
     * @throws BizException 不是旬、月、季、年（2821）
     */
    public static DisclosureWholePeriod parse(String text) {
        for (DisclosureWholePeriod period : DisclosureWholePeriod.values()) {
            if (period.name().equals(text)) {
                return period;
            }
        }
        throw new BizException(DisclosureParamErrorCode.WHOLE_PERIOD_INVALID);
    }
}
