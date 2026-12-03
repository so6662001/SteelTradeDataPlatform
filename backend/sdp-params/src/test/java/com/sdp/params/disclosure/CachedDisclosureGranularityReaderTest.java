package com.sdp.params.disclosure;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.disclosure.DisclosureTestKit.COMMON;
import static com.sdp.params.disclosure.DisclosureTestKit.HOT_ROLLED;
import static com.sdp.params.disclosure.DisclosureTestKit.HOT_ROLLED_COIL;
import static com.sdp.params.disclosure.DisclosureTestKit.PIPE;
import static com.sdp.params.disclosure.DisclosureTestKit.UNCONFIGURED;
import static com.sdp.params.disclosure.DisclosureTestKit.json;
import static com.sdp.params.disclosure.DisclosureTestKit.value;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.sdp.common.error.BizException;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.ParamViews.ChangeView;
import java.time.Duration;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** 给披露组件、查询引擎用的只读读取入口：带短缓存，读不到时不放宽。 */
class CachedDisclosureGranularityReaderTest {

    private final DisclosureTestKit d = new DisclosureTestKit();
    private final long[] nanos = {0L};
    private final CachedDisclosureGranularityReader reader = new CachedDisclosureGranularityReader(d.granularity,
            d.paramReader, d.kit.paramClock, Duration.ofSeconds(5), () -> nanos[0]);

    private void tighten(String categoryCode, String value) {
        ChangeView submitted = d.kit.as(AUDITOR, () -> d.kit.service.submit(d.now(categoryCode, value)));
        d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));
    }

    private void global(String code, String value) {
        LocalDateTime now = d.kit.now();
        d.platformStore.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, code, 1, value, now, 1L), now);
    }

    @Test
    void 读到各大类现行的配置_没有配置的大类按最粗的一组() {
        DisclosureGranularitySnapshot snapshot = reader.snapshot();

        assertThat(snapshot.configured(HOT_ROLLED_COIL).granularity()).isEqualTo(HOT_ROLLED);
        assertThat(snapshot.configured(PIPE).granularity()).isEqualTo(COMMON);
        assertThat(snapshot.configured(PIPE).initial()).isTrue();
        assertThat(snapshot.configured(UNCONFIGURED).granularity()).isEqualTo(DisclosureGranularity.FALLBACK);
        // 实际执行的：没有配置的大类整周期跟默认值（旬）
        assertThat(snapshot.effective(UNCONFIGURED))
                .isEqualTo(value("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", "TEN_DAY"));
        assertThat(snapshot.globalRegion()).isEqualTo(DisclosureRegionGrain.CITY);
        assertThat(snapshot.globalTime()).isEqualTo(DisclosureTimeGrain.DAY);
        assertThat(snapshot.defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(snapshot.revision()).isZero();
        assertThat(snapshot.loadedAt()).isEqualTo(d.kit.now());
    }

    @Test
    void 有效期内走缓存_不读库_过了有效期重新读() {
        reader.snapshot();
        int reads = d.granularity.reads();

        nanos[0] = Duration.ofMillis(4999).toNanos();
        reader.snapshot();
        reader.snapshot();
        assertThat(d.granularity.reads()).isEqualTo(reads);

        nanos[0] = Duration.ofSeconds(5).toNanos();
        reader.snapshot();
        assertThat(d.granularity.reads()).isEqualTo(reads + 1);
    }

    @Test
    void 变更生效以后_缓存过期前读到旧的_过期后读到新的_fresh马上读到新的() {
        assertThat(reader.snapshot().configured(HOT_ROLLED_COIL).versionNo()).isZero();
        String tighter = json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
        tighten(HOT_ROLLED_COIL, tighter);

        assertThat(reader.snapshot().configured(HOT_ROLLED_COIL).granularity()).isEqualTo(HOT_ROLLED);
        assertThat(reader.fresh().configured(HOT_ROLLED_COIL).granularity())
                .isEqualTo(DisclosureGranularityCodec.parse(tighter));
        // fresh 读到的同时更新了缓存
        assertThat(reader.snapshot().configured(HOT_ROLLED_COIL).versionNo()).isEqualTo(1);
        assertThat(reader.snapshot().revision()).isEqualTo(1);
    }

    @Test
    void 待复核和待生效的变更读不到() {
        d.kit.as(AUDITOR, () -> d.kit.service.submit(
                d.now(HOT_ROLLED_COIL, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"))));
        ChangeView loosen = d.kit.as(AUDITOR, () -> d.kit.service.submit(d.at(PIPE,
                json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY"), d.kit.now().plusDays(7), null)));
        d.kit.as(SUPER, () -> d.kit.service.approve(loosen.change().changeId(), "同意"));

        DisclosureGranularitySnapshot snapshot = reader.fresh();

        assertThat(snapshot.configured(HOT_ROLLED_COIL).granularity()).isEqualTo(HOT_ROLLED);
        assertThat(snapshot.configured(PIPE).granularity()).isEqualTo(COMMON);
    }

    @Test
    void 实际起作用的粒度_和全平台参数合并_全平台收紧以后各大类跟着收紧() {
        global("disclosure.finestRegion", "PROVINCE");
        global("disclosure.finestTime", "TEN_DAY");

        DisclosureGranularitySnapshot snapshot = reader.fresh();

        // 大类自己的配置没有变
        assertThat(snapshot.configured(HOT_ROLLED_COIL).granularity()).isEqualTo(HOT_ROLLED);
        // 起作用的是合并以后的：地级市变省，日变旬；品名以下只到全国，整周期不比品名一级细
        assertThat(snapshot.effective(HOT_ROLLED_COIL))
                .isEqualTo(value("PROVINCE", "TEN_DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY"));
        assertThat(snapshot.effective(PIPE)).isEqualTo(value("PROVINCE", "TEN_DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        assertThat(snapshot.globalRegion()).isEqualTo(DisclosureRegionGrain.PROVINCE);
        assertThat(snapshot.globalTime()).isEqualTo(DisclosureTimeGrain.TEN_DAY);
    }

    @Test
    void 全平台的最细时间粒度是日T加1或日T加3时_都算日() {
        global("disclosure.finestTime", "DAY_T3");

        assertThat(reader.fresh().globalTime()).isEqualTo(DisclosureTimeGrain.DAY);
        assertThat(reader.fresh().effective(HOT_ROLLED_COIL))
                .isEqualTo(value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "TEN_DAY"));
    }

    @Test
    void 读不到时不放宽_不用起步值_不用过期的缓存() {
        tighten(HOT_ROLLED_COIL, json("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH"));
        assertThat(reader.snapshot().configured(HOT_ROLLED_COIL).versionNo()).isEqualTo(1);

        d.granularity.failReads(true);
        // 缓存还在有效期里：照用
        nanos[0] = Duration.ofSeconds(4).toNanos();
        assertThat(reader.snapshot().configured(HOT_ROLLED_COIL).versionNo()).isEqualTo(1);
        // 过期了又读不到：报错，不给任何值
        nanos[0] = Duration.ofSeconds(6).toNanos();
        BizException error = catchThrowableOfType(BizException.class, reader::snapshot);
        assertThat(error.errorCode()).isEqualTo(DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE);
        assertThat(error.getMessage()).doesNotContain("测试里故意的");
        assertThat(catchThrowableOfType(BizException.class, reader::fresh).errorCode())
                .isEqualTo(DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE);

        // 库恢复以后接着读
        d.granularity.failReads(false);
        assertThat(reader.snapshot().configured(HOT_ROLLED_COIL).versionNo()).isEqualTo(1);
    }

    @Test
    void 全平台参数读不到时也不放宽_原样报参数读不到() {
        reader.snapshot();
        d.platformStore.failReads(true);
        nanos[0] = Duration.ofSeconds(6).toNanos();

        assertThat(catchThrowableOfType(BizException.class, reader::snapshot).errorCode())
                .isEqualTo(ParamErrorCode.PARAMS_UNAVAILABLE);
    }

    @Test
    void 全平台参数的取值不认识时_按读不到处理() {
        global("disclosure.finestRegion", "COUNTY");

        assertThat(catchThrowableOfType(BizException.class, reader::fresh).errorCode())
                .isEqualTo(ParamErrorCode.PARAMS_UNAVAILABLE);
    }

    // ---------------------------------------------------------------- 整周期：实际执行的值（T-M4-25）

    @Test
    void 实际执行的整周期_没有单独设的跟默认值_单独设的取两者里更粗的() {
        // 默认值旬：热轧板卷没有单独设，按旬；管材单独设了月，按月
        DisclosureGranularitySnapshot tenDay = reader.fresh();
        assertThat(tenDay.effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        assertThat(tenDay.effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(tenDay.configured(HOT_ROLLED_COIL).granularity().wholePeriodSet()).isFalse();
        assertThat(tenDay.configured(PIPE).granularity().wholePeriodSet()).isTrue();

        // 默认值改粗到季：没有单独设的跟着到季；管材单独设的月比季细，按季执行，单独设的记录不改
        d.defaultWholePeriod("QUARTER");
        DisclosureGranularitySnapshot quarter = reader.fresh();
        assertThat(quarter.defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(quarter.effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(quarter.effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(quarter.effective(UNCONFIGURED).wholePeriod()).isEqualTo(DisclosureWholePeriod.QUARTER);
        assertThat(quarter.configured(PIPE).granularity()).isEqualTo(COMMON);
        assertThat(quarter.configured(PIPE).versionNo()).isZero();
        assertThat(d.granularity.versions(PIPE)).hasSize(1);

        // 默认值再改回月：管材单独设的月又和默认值一样粗，按月
        d.defaultWholePeriod("MONTH");
        assertThat(reader.fresh().effective(PIPE).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(reader.fresh().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
    }

    @Test
    void 默认值的变更生效以后_缓存过期前按旧的_过期后按新的_fresh马上按新的() {
        assertThat(reader.snapshot().effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        // 走参数中心改默认值：调粗是收紧，另一人复核通过后即生效
        ChangeView submitted = d.kit.as(AUDITOR,
                () -> d.kit.service.submit(d.kit.platformNow("disclosure.wholePeriod", "MONTH")));
        // 待复核的读不到
        assertThat(reader.fresh().defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.TEN_DAY);
        d.kit.as(SUPER, () -> d.kit.service.approve(submitted.change().changeId(), "同意"));

        nanos[0] = Duration.ofSeconds(6).toNanos();
        DisclosureGranularitySnapshot snapshot = reader.snapshot();
        assertThat(snapshot.defaultWholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        assertThat(snapshot.effective(HOT_ROLLED_COIL).wholePeriod()).isEqualTo(DisclosureWholePeriod.MONTH);
        // 大类的版本没有变
        assertThat(snapshot.revision()).isZero();
    }

    @Test
    void 实际执行的地区_表里还留着省或地级市的行_读得出来但按全国执行() {
        // 迁移脚本执行以前的库、或者以前复核通过后来才生效的变更，现行表里可能还有省、地级市
        d.granularity.seed("T_M4_24_LEGACY", value("CITY", "DAY", "SPEC_BAND", "CITY", "TEN_DAY"));

        DisclosureGranularitySnapshot snapshot = reader.fresh();

        assertThat(snapshot.configured("T_M4_24_LEGACY").granularity().subProductRegion())
                .isEqualTo(DisclosureSubProductRegion.CITY);
        assertThat(snapshot.effective("T_M4_24_LEGACY").subProductRegion())
                .isEqualTo(DisclosureSubProductRegion.NATIONAL);
        for (var row : snapshot.all()) {
            assertThat(snapshot.effective(row.categoryCode()).subProductRegion()).as(row.categoryCode())
                    .isEqualTo(DisclosureSubProductRegion.NATIONAL);
            assertThat(snapshot.effective(row.categoryCode()).wholePeriod()).as(row.categoryCode()).isNotNull();
        }
    }

    @Test
    void 默认值读到不认识的取值时_按读不到处理_不猜一个值() {
        global("disclosure.wholePeriod", "DAY");

        BizException error = catchThrowableOfType(BizException.class, reader::fresh);

        assertThat(error).isNotNull();
        assertThat(error.errorCode().httpStatus()).isEqualTo(503);
    }

    @Test
    void 缓存的有效期最长一分钟_不能是负的() {
        assertThatIllegalArgumentException().isThrownBy(() -> new CachedDisclosureGranularityReader(d.granularity,
                d.paramReader, d.kit.paramClock, Duration.ofSeconds(61)));
        assertThatIllegalArgumentException().isThrownBy(() -> new CachedDisclosureGranularityReader(d.granularity,
                d.paramReader, d.kit.paramClock, Duration.ofSeconds(-1)));
        assertThat(new CachedDisclosureGranularityReader(d.granularity, d.paramReader, d.kit.paramClock,
                Duration.ZERO).snapshot()).isNotNull();
    }
}
