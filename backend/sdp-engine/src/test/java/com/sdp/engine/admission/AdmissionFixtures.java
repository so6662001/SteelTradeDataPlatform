package com.sdp.engine.admission;

import com.sdp.common.params.EffectiveParam;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.masterdata.category.Category;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryStatus;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.category.MeasureType;
import com.sdp.masterdata.category.Product;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 准入组件单元测试用的替身：品类树、披露粒度、参数、可见范围、品类有效池、范围外请求的去处。 */
final class AdmissionFixtures {

    /** 测试里的“今天”：2026-12-03（东八区）。 */
    static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    static final long REBAR = 700101L;
    static final long WIRE_ROD = 700102L;
    static final long CONSTRUCTION_OTHER = 700199L;
    static final long HOT_COIL = 700201L;
    static final long WELDED_PIPE = 700501L;
    static final long SEAMLESS_PIPE = 700502L;
    static final long SPECIAL_BAR = 700701L;
    static final long STAINLESS_PLATE = 700801L;
    static final long FASTENER = 700901L;

    private AdmissionFixtures() {
    }

    static Clock clock() {
        return Clock.fixed(TODAY.atTime(12, 0).atZone(QueryAdmission.ZONE).toInstant(), QueryAdmission.ZONE);
    }

    // ---- 品类树

    static final class FakeDirectory implements CategoryDirectory {

        private final Map<String, Category> categories = new LinkedHashMap<>();
        private final Map<Long, ProductInfo> products = new LinkedHashMap<>();
        int productCalls;
        int treeCalls;

        FakeDirectory() {
            DimensionTemplate rebar = template(7101, "REBAR", "SPEC");
            DimensionTemplate plate = template(7102, "PLATE", "THICKNESS", "WIDTH");
            DimensionTemplate pipe = template(7103, "PIPE", "SPEC", "WALL_THICKNESS");
            DimensionTemplate other = template(7105, "OTHER", "SPEC");
            category(1, "CONSTRUCTION_STEEL", true);
            category(2, "HOT_ROLLED_COIL", true);
            category(5, "PIPE", true);
            category(7, "SPECIAL_STEEL", true);
            category(8, "STAINLESS_STEEL", true);
            category(9, "AUX_MATERIAL", false);
            product(REBAR, "CONSTRUCTION_STEEL", rebar, 5, false);
            product(WIRE_ROD, "CONSTRUCTION_STEEL", rebar, 4, false);
            product(CONSTRUCTION_OTHER, "CONSTRUCTION_STEEL", other, 1, true);
            product(HOT_COIL, "HOT_ROLLED_COIL", plate, 4, false);
            product(WELDED_PIPE, "PIPE", pipe, 4, false);
            product(SEAMLESS_PIPE, "PIPE", pipe, 3, false);
            product(SPECIAL_BAR, "SPECIAL_STEEL", rebar, 4, false);
            product(STAINLESS_PLATE, "STAINLESS_STEEL", plate, 4, false);
            product(FASTENER, "AUX_MATERIAL", other, 4, false);
        }

        private static DimensionTemplate template(long id, String code, String... dims) {
            List<DimensionTemplate.Dim> list = new ArrayList<>();
            for (int i = 0; i < dims.length; i++) {
                list.add(new DimensionTemplate.Dim(id * 10 + i + 1, i + 1, dims[i], dims[i],
                        DimensionTemplate.ValueKind.DISCRETE, null, dims[i], true, null));
            }
            return new DimensionTemplate(id, code, code, "OTHER".equals(code), 1, list);
        }

        private void category(long id, String code, boolean steel) {
            categories.put(code, new Category(id, code, code, steel,
                    steel ? MeasureType.TONNAGE : MeasureType.QUANTITY, true, 4, (int) id, CategoryStatus.ENABLED, 0));
        }

        private void product(long id, String categoryCode, DimensionTemplate template, int depth, boolean longTail) {
            Category category = categories.get(categoryCode);
            products.put(id, new ProductInfo(new Product(id, category.categoryId(), "P" + id, template.templateId(),
                    null, null, null, longTail, depth, (int) (id % 100), CategoryStatus.ENABLED, 0), category,
                    template));
        }

        @Override
        public Map<String, CategoryFacts> lookup(Collection<String> categoryCodes) {
            Map<String, CategoryFacts> found = new LinkedHashMap<>();
            for (String code : categoryCodes) {
                Category category = categories.get(code);
                if (category != null) {
                    found.put(code, new CategoryFacts(category.categoryId(), category.code(), category.name(),
                            category.enabled(), category.accepted(), category.steel(), category.measureType()));
                }
            }
            return found;
        }

        @Override
        public List<CategoryFacts> categories() {
            return List.copyOf(lookup(categories.keySet()).values());
        }

        @Override
        public CategoryTree tree() {
            treeCalls++;
            List<CategoryNode> nodes = new ArrayList<>();
            for (Category category : categories.values()) {
                nodes.add(new CategoryNode(category, products.values().stream()
                        .filter(info -> info.category().equals(category))
                        .map(info -> new ProductNode(info.product(), info.template())).toList()));
            }
            return new CategoryTree(nodes);
        }

        @Override
        public Optional<ProductInfo> product(long productId) {
            productCalls++;
            return Optional.ofNullable(products.get(productId));
        }

        @Override
        public List<DimensionTemplate> templates() {
            return products.values().stream().map(ProductInfo::template).distinct().toList();
        }

        @Override
        public Optional<UnitMatch> matchUnit(long productId, String uploadUnit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CompatCheck> checkCompat(long productId, String materialCode) {
            throw new UnsupportedOperationException();
        }
    }

    // ---- 披露粒度：照 V182 的种子，整周期照 V190 都取旬

    static final class FakeGranularity implements DisclosureGranularityReader {

        private final Map<String, CategoryDisclosureGranularity> rows = new LinkedHashMap<>();
        int snapshots;

        FakeGranularity() {
            set("CONSTRUCTION_STEEL", DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY,
                    DisclosureSpecLevel.SPEC_BAND, DisclosureWholePeriod.TEN_DAY, 0);
            set("HOT_ROLLED_COIL", DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY,
                    DisclosureSpecLevel.SPEC_BAND, DisclosureWholePeriod.TEN_DAY, 0);
            set("PIPE", DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY, DisclosureSpecLevel.SPEC_BAND,
                    DisclosureWholePeriod.TEN_DAY, 0);
            set("SPECIAL_STEEL", DisclosureRegionGrain.PROVINCE, DisclosureTimeGrain.TEN_DAY,
                    DisclosureSpecLevel.MATERIAL, DisclosureWholePeriod.TEN_DAY, 0);
            set("STAINLESS_STEEL", DisclosureRegionGrain.PROVINCE, DisclosureTimeGrain.TEN_DAY,
                    DisclosureSpecLevel.PRODUCT, DisclosureWholePeriod.TEN_DAY, 0);
            set("AUX_MATERIAL", DisclosureRegionGrain.PROVINCE, DisclosureTimeGrain.DAY,
                    DisclosureSpecLevel.SPEC_BAND, DisclosureWholePeriod.TEN_DAY, 0);
        }

        /**
         * 品名以下可组合的地区故意给成和品名一级一样细（2026-12 以前的配置里有到省、到市的，现在只能配全国，
         * 老的写法读得出来）：准入不得拿它当依据。
         */
        void set(String code, DisclosureRegionGrain region, DisclosureTimeGrain time, DisclosureSpecLevel spec,
                 DisclosureWholePeriod wholePeriod, int version) {
            rows.put(code, new CategoryDisclosureGranularity(code,
                    new DisclosureGranularity(region, time, spec, DisclosureSubProductRegion.valueOf(region.name()),
                            wholePeriod), version,
                    version == 0 ? null : LocalDateTime.of(2026, 12, 1, 0, 0), version == 0 ? null : 1L));
        }

        void wholePeriod(String code, DisclosureWholePeriod wholePeriod, int version) {
            DisclosureGranularity old = rows.get(code).granularity();
            set(code, old.finestRegion(), old.finestTime(), old.specLevel(), wholePeriod, version);
        }

        @Override
        public DisclosureGranularitySnapshot snapshot() {
            snapshots++;
            // 整周期的全平台默认值取最细的旬：各大类实际执行的就是它自己设的
            return new DisclosureGranularitySnapshot(rows.values(), DisclosureRegionGrain.CITY,
                    DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY, LocalDateTime.of(2026, 12, 3, 12, 0));
        }

        @Override
        public DisclosureGranularitySnapshot fresh() {
            return snapshot();
        }
    }

    // ---- 参数：登记的全部参数，默认值；可以单独改一个

    static final class FakeParams implements ParamReader {

        private final Map<String, EffectiveParam> values = new LinkedHashMap<>();

        FakeParams() {
            for (ParamDefinition definition : PlatformParams.all()) {
                values.put(definition.code(), new EffectiveParam(definition, definition.defaultValue(), 0, null, true));
            }
        }

        void set(ParamDefinition definition, String value, int version) {
            values.put(definition.code(), new EffectiveParam(definition, value, version,
                    LocalDateTime.of(2026, 12, 1, 0, 0), false));
        }

        void unreadable(ParamDefinition definition) {
            values.remove(definition.code());
        }

        @Override
        public ParamSnapshot snapshot() {
            return new ParamSnapshot(values, Map.of(), LocalDateTime.of(2026, 12, 3, 12, 0));
        }

        @Override
        public ParamSnapshot fresh() {
            return snapshot();
        }
    }

    // ---- 可见范围：企业 → 大类，照种子企业的资格

    static final class FakeScopes implements VisibleScopeSource {

        final Map<Long, Set<String>> byEnterprise = new LinkedHashMap<>();
        final List<QuerySubject> asked = new ArrayList<>();

        FakeScopes() {
            byEnterprise.put(9705001L, Set.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL"));
            byEnterprise.put(9705002L, Set.of("AUX_MATERIAL"));
            byEnterprise.put(9705003L, Set.of());
            byEnterprise.put(9705021L, Set.of("PIPE"));
            byEnterprise.put(9705030L, Set.of("CONSTRUCTION_STEEL", "SPECIAL_STEEL", "STAINLESS_STEEL"));
        }

        @Override
        public Set<String> visibleCategoryCodes(QuerySubject subject) {
            asked.add(subject);
            return byEnterprise.getOrDefault(subject.enterpriseId(), Set.of());
        }
    }

    // ---- 品类有效池：每个大类一个家数，整个范围一段；没有登记的大类不返回

    static final class FakePools implements CategoryPoolSource {

        final Map<String, List<PoolCount>> fixed = new LinkedHashMap<>();
        final Map<String, Integer> flat = new LinkedHashMap<>();
        final List<String> asked = new ArrayList<>();

        FakePools all(int enterprises) {
            for (String code : List.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "PIPE", "SPECIAL_STEEL",
                    "STAINLESS_STEEL", "AUX_MATERIAL")) {
                flat.put(code, enterprises);
            }
            return this;
        }

        @Override
        public List<PoolCount> effectivePools(QuerySubject subject, String categoryCode, DateSpan span) {
            asked.add(categoryCode);
            if (fixed.containsKey(categoryCode)) {
                return fixed.get(categoryCode);
            }
            Integer enterprises = flat.get(categoryCode);
            return enterprises == null ? List.of() : List.of(new PoolCount(span, enterprises));
        }
    }

    static final class RecordingSink implements OutOfScopeRequestSink {

        final List<String> records = new ArrayList<>();
        boolean failing;

        @Override
        public void record(QuerySubject subject, QueryExit exit, String categoryCode) {
            if (failing) {
                throw new IllegalStateException("记不上");
            }
            records.add(subject.enterpriseId() + "|" + subject.accountKey() + "|" + exit + "|" + categoryCode);
        }
    }
}
