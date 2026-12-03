package com.sdp.params.disclosure;

import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.CachedParamReader;
import com.sdp.params.EffectiveMode;
import com.sdp.params.EffectiveStores;
import com.sdp.params.InMemoryParamChangeStore;
import com.sdp.params.InMemoryParamEffectiveStore;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamClock;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.params.ParamTestKit;
import com.sdp.params.SubmitCommand;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 测试里搭一套带分品类披露粒度的参数中心：在 {@link ParamTestKit} 上多登记这一种变更类型，
 * 规则的存取外面包上生效时写披露粒度两张表的那一层，登记上整周期默认值改粗时带着大类一起变粗的那个组件，大类用内存里的一份（T-M4-03 测试用，带 T_M4_03 字样的是造出来的大类）。
 */
public final class DisclosureTestKit {

    /** 热轧板卷的起步值：地级市、日、规格段；品名以下全国，整周期不单独设（跟全平台默认值，起步是旬）。 */
    public static final DisclosureGranularity HOT_ROLLED = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", null);
    /** 测试里管材、停用的大类用的一组：地级市、日、规格段；品名以下全国，整周期单独设成月（比默认值旬粗）。 */
    public static final DisclosureGranularity COMMON = value("CITY", "DAY", "SPEC_BAND", "NATIONAL", "MONTH");
    /** 测试里不锈钢用的一组：省、旬、品名；品名以下全国，整周期单独设成月。 */
    public static final DisclosureGranularity STAINLESS = value("PROVINCE", "TEN_DAY", "PRODUCT", "NATIONAL", "MONTH");

    public static final String HOT_ROLLED_COIL = "HOT_ROLLED_COIL";
    public static final String PIPE = "PIPE";
    public static final String STAINLESS_STEEL = "STAINLESS_STEEL";
    /** 停用的大类。 */
    public static final String DISABLED = "T_M4_03_DISABLED";
    /** 品类树里有、披露粒度的表里没有行的大类（新建的大类）。 */
    public static final String UNCONFIGURED = "T_M4_03_NEW";

    public final InMemoryCategories categories = new InMemoryCategories();
    public final InMemoryGranularityStore granularity = new InMemoryGranularityStore();
    public final InMemoryParamEffectiveStore platformStore = new InMemoryParamEffectiveStore();
    public final InMemoryParamEffectiveStore ruleStore = new InMemoryParamEffectiveStore();
    public final CachedParamReader paramReader;
    public final DisclosureGranularityChangeType type;
    public final DisclosureGranularityHistory history;
    public final ParamTestKit kit;
    private final ParamEffectiveStore platform;

    /** 全用内存里的存取。 */
    public DisclosureTestKit() {
        this(null, null, null, null, 1000L);
        granularity.seed(HOT_ROLLED_COIL, HOT_ROLLED);
        granularity.seed(PIPE, COMMON);
        granularity.seed(STAINLESS_STEEL, STAINLESS);
        granularity.seed(DISABLED, COMMON);
    }

    /** 连真库的：变更单、参数、规则、披露粒度四处的存取都给进来；给 null 的用内存里的。 */
    public DisclosureTestKit(ParamChangeStore changes, EffectiveStores stores, DisclosureGranularityStore store,
            TransactionTemplate transaction, long firstId) {
        categories.put(HOT_ROLLED_COIL, "热轧板卷", true, 4);
        categories.put(PIPE, "管材", true, 4);
        categories.put(STAINLESS_STEEL, "不锈钢", true, 2);
        categories.put(DISABLED, "T-M4-03 停用的大类", false, 4);
        categories.put(UNCONFIGURED, "T-M4-03 新建的大类", true, 3);
        this.platform = stores == null ? platformStore : stores.platform();
        ParamEffectiveStore rules = stores == null ? ruleStore : stores.rules();
        DisclosureGranularityStore granularityStore = store == null ? granularity : store;
        // 读全平台参数不带缓存：测试里改了全平台参数马上要看得到
        this.paramReader = new CachedParamReader(platform, new ParamClock(Clock.systemUTC()), Duration.ZERO);
        this.type = new DisclosureGranularityChangeType(categories, granularityStore, paramReader);
        EffectiveStores recording = new EffectiveStores(platform,
                new GranularityRecordingStore(rules, granularityStore));
        // 和业务后台里装的一样：整周期默认值改粗时，单独设得更细的大类跟着变粗（T-M4-25）
        this.kit = new ParamTestKit(changes == null ? new InMemoryParamChangeStore() : changes, recording,
                transaction == null ? ParamTestKit.noTransaction() : transaction, firstId,
                built -> List.of(new DisclosureWholePeriodFollowUp(granularityStore, recording.platform(),
                        recording.rules(), () -> built.audit,
                        code -> categories.find(code).map(DisclosureCategory::name).orElse(code))),
                type);
        this.history = new DisclosureGranularityHistory(granularityStore, kit.paramClock);
    }

    public static DisclosureGranularity value(String finestRegion, String finestTime, String specLevel,
            String subProductRegion, String wholePeriod) {
        return new DisclosureGranularity(DisclosureRegionGrain.valueOf(finestRegion),
                DisclosureTimeGrain.valueOf(finestTime), DisclosureSpecLevel.valueOf(specLevel),
                DisclosureSubProductRegion.valueOf(subProductRegion),
                wholePeriod == null ? null : DisclosureWholePeriod.valueOf(wholePeriod));
    }

    /** 变更内容的写法。wholePeriod 给 null 是不单独设整周期，写出来是 JSON 的 null。 */
    public static String json(String finestRegion, String finestTime, String specLevel, String subProductRegion,
            String wholePeriod) {
        return "{\"finestRegion\":\"" + finestRegion + "\",\"finestTime\":\"" + finestTime + "\",\"specLevel\":\""
                + specLevel + "\",\"subProductRegion\":\"" + subProductRegion + "\",\"wholePeriod\":"
                + (wholePeriod == null ? "null" : "\"" + wholePeriod + "\"") + "}";
    }

    /** 把“品名以下查询的整周期”的全平台默认值直接改成这个值（不走复核），用来摆出“默认值已经是月”这类局面。 */
    public void defaultWholePeriod(String value) {
        LocalDateTime now = kit.now();
        int version = platform.find(PlatformParams.CHANGE_TYPE, "disclosure.wholePeriod")
                .map(content -> content.versionNo() + 1).orElse(1);
        platform.put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.wholePeriod", version, value,
                now, 9_000L + version), now);
    }

    public static String json(DisclosureGranularity value) {
        return DisclosureGranularityCodec.canonical(value);
    }

    /**
     * 提交一个大类披露粒度的变更，复核通过后即生效。只有收紧的变更能这样提交，并且要关闭提前公告：
     * 收紧的由 {@link ParamTestKit#command} 替它关闭公告并填上原因。
     */
    public SubmitCommand now(String categoryCode, String json) {
        return kit.command(DisclosureGranularityChangeType.CODE, categoryCode, json, "T-M4-03 测试用的变更原因",
                EffectiveMode.ON_APPROVAL, null, null);
    }

    /** 提交一个大类披露粒度的变更，指定时间生效。收紧的、公告天数没填的按关闭提前公告提交。 */
    public SubmitCommand at(String categoryCode, String json, LocalDateTime effectiveAt, Integer announceDays) {
        return kit.command(DisclosureGranularityChangeType.CODE, categoryCode, json, "T-M4-03 测试用的变更原因",
                EffectiveMode.AT_TIME, effectiveAt, announceDays);
    }

    /** 内存里的大类。 */
    public static final class InMemoryCategories implements DisclosureCategoryLookup {

        private final Map<String, DisclosureCategory> byCode = new LinkedHashMap<>();
        private int allCalls;

        public void put(String code, String name, boolean enabled, Integer depth) {
            byCode.put(code, new DisclosureCategory(code, name, enabled, depth));
        }

        public void remove(String code) {
            byCode.remove(code);
        }

        /** all() 被调了几次。 */
        public int allCalls() {
            return allCalls;
        }

        @Override
        public Optional<DisclosureCategory> find(String categoryCode) {
            return Optional.ofNullable(byCode.get(categoryCode));
        }

        @Override
        public List<DisclosureCategory> all() {
            allCalls++;
            return List.copyOf(byCode.values());
        }
    }

    /** 内存里的披露粒度两张表。 */
    public static final class InMemoryGranularityStore implements DisclosureGranularityStore {

        private final Map<String, CategoryDisclosureGranularity> current = new LinkedHashMap<>();
        private final List<CategoryDisclosureGranularity> versions = new ArrayList<>();
        private volatile boolean failReads;
        private volatile boolean failWrites;
        private int reads;

        /** 放一个大类的起步值（版本号 0）。 */
        public void seed(String categoryCode, DisclosureGranularity value) {
            CategoryDisclosureGranularity row = new CategoryDisclosureGranularity(categoryCode, value, 0, null, null);
            current.put(categoryCode, row);
            versions.add(row);
        }

        /** 设成 true 以后读都出错，用来看“读不到时不放宽”。 */
        public void failReads(boolean failing) {
            this.failReads = failing;
        }

        /** 设成 true 以后写都出错，用来看“写不进去时变更不生效”。 */
        public void failWrites(boolean failing) {
            this.failWrites = failing;
        }

        /** findAll 被调了几次。 */
        public int reads() {
            return reads;
        }

        @Override
        public synchronized List<CategoryDisclosureGranularity> findAll() {
            reads++;
            requireReadable();
            return List.copyOf(current.values());
        }

        @Override
        public synchronized List<CategoryDisclosureGranularity> versions(String categoryCode) {
            requireReadable();
            return versions.stream().filter(v -> v.categoryCode().equals(categoryCode))
                    .sorted((a, b) -> Integer.compare(b.versionNo(), a.versionNo())).toList();
        }

        @Override
        public synchronized Optional<CategoryDisclosureGranularity> version(String categoryCode, int versionNo) {
            requireReadable();
            return versions.stream()
                    .filter(v -> v.categoryCode().equals(categoryCode) && v.versionNo() == versionNo).findFirst();
        }

        @Override
        public synchronized void record(CategoryDisclosureGranularity version, LocalDateTime now) {
            if (failWrites) {
                throw new IllegalStateException("写不进去（测试里故意的）");
            }
            if (version(version.categoryCode(), version.versionNo()).isPresent()) {
                throw new IllegalStateException("版本重复：" + version.categoryCode() + " " + version.versionNo());
            }
            versions.add(version);
            current.put(version.categoryCode(), version);
        }

        private void requireReadable() {
            if (failReads) {
                throw new IllegalStateException("读不到（测试里故意的）");
            }
        }
    }
}
