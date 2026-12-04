package com.sdp.engine.admission;

import static com.sdp.engine.admission.AdmissionFixtures.FASTENER;
import static com.sdp.engine.admission.AdmissionFixtures.HOT_COIL;
import static com.sdp.engine.admission.AdmissionFixtures.REBAR;
import static com.sdp.engine.admission.AdmissionFixtures.SEAMLESS_PIPE;
import static com.sdp.engine.admission.AdmissionFixtures.SPECIAL_BAR;
import static com.sdp.engine.admission.AdmissionFixtures.STAINLESS_PLATE;
import static com.sdp.engine.admission.AdmissionFixtures.WELDED_PIPE;
import static com.sdp.engine.admission.AdmissionFixtures.WIRE_ROD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.engine.admission.AdmissionFixtures.FakeDirectory;
import com.sdp.engine.admission.AdmissionFixtures.FakeGranularity;
import com.sdp.engine.admission.AdmissionFixtures.FakeParams;
import com.sdp.engine.admission.AdmissionFixtures.FakePools;
import com.sdp.engine.admission.AdmissionFixtures.FakeScopes;
import com.sdp.engine.admission.AdmissionFixtures.RecordingSink;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 准入组件整体：查询形态（PRD 08 第 1.1 节第 2 步）、可见范围（第 4 步）、品类有效池（第 5 步）。
 * 品类树、披露粒度、参数、范围、有效池都用替身；连真库的在聚合服务的 AggregatorQueryAdmissionIT
 * 和上游查询服务的 UpstreamQueryAdmissionWiringTest。
 */
class QueryAdmissionTest {

    /** 资格大类：建筑钢材、热轧板卷。 */
    private static final QuerySubject MILL = new QuerySubject(9705001L, "U:9705101");
    /** 资格大类：管材。 */
    private static final QuerySubject PIPE_MILL = new QuerySubject(9705021L, "U:9705121");
    /** 资格大类：建筑钢材、特钢、不锈钢。 */
    private static final QuerySubject WIDE_MILL = new QuerySubject(9705030L, "A:9705130");
    /** 没有有效资格。 */
    private static final QuerySubject UNQUALIFIED = new QuerySubject(9705003L, "U:9705103");

    private FakeDirectory directory;
    private FakeGranularity granularity;
    private FakeParams params;
    private FakeScopes scopes;
    private FakePools pools;
    private RecordingSink sink;
    private QueryAdmission admission;

    @BeforeEach
    void setUp() {
        directory = new FakeDirectory();
        granularity = new FakeGranularity();
        params = new FakeParams();
        scopes = new FakeScopes();
        pools = new FakePools().all(25);
        sink = new RecordingSink();
        admission = new QueryAdmission(scopes, pools, sink, directory, granularity, params,
                AdmissionFixtures.clock());
    }

    private AdmittedQuery admit(QuerySubject subject, Shapes shapes) {
        return admission.admit(subject, shapes.request());
    }

    private void assertRejected(QuerySubject subject, Shapes shapes, QueryRejectReason reason) {
        assertThatThrownBy(() -> admit(subject, shapes)).isInstanceOfSatisfying(QueryRejectedException.class, e -> {
            assertThat(e.reason()).isEqualTo(reason);
            assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
            assertThat(e.errorCode().code()).isEqualTo(2003);
        });
    }

    private void assertNoSuchCategory(QuerySubject subject, Shapes shapes) {
        assertThatThrownBy(() -> admit(subject, shapes)).isExactlyInstanceOf(BizException.class)
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("无此品类");
                    assertThat(e.getCause()).isNull();
                });
    }

    // ================= 第 4 步：可见范围 =================

    @Nested
    class VisibleScope {

        @Test
        void scopeComesFromTheQualificationRegisterOfTheLoggedInSubject() {
            AdmittedQuery mill = admit(MILL, Shapes.query().rows("CATEGORY"));
            assertThat(mill.visibleCategories()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
            assertThat(mill.categories()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
            assertThat(mill.products()).isEmpty();
            assertThat(scopes.asked).containsExactly(MILL);

            // 同一个请求，换一个主体，范围跟着主体走
            AdmittedQuery pipeMill = admit(PIPE_MILL, Shapes.query().rows("CATEGORY"));
            assertThat(pipeMill.visibleCategories()).containsExactly("PIPE");
            assertThat(pipeMill.categories()).containsExactly("PIPE");
        }

        /** 请求里没有任何能带进企业、范围的字段：范围不取自请求参数。 */
        @Test
        void requestHasNoFieldThatCouldCarryAnEnterpriseOrAScope() {
            assertThat(QueryShapeRequest.class.getRecordComponents()).extracting(c -> c.getName())
                    .containsExactly("exit", "rows", "cols", "filters", "from", "to", "timeGrain");
        }

        @Test
        void selectingCategoriesNarrowsButNeverWidens() {
            AdmittedQuery one = admit(MILL, Shapes.query().rows("PRODUCT").filter("CATEGORY", "HOT_ROLLED_COIL"));
            assertThat(one.categories()).containsExactly("HOT_ROLLED_COIL");
            assertThat(one.visibleCategories()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
            assertThat(one.granularities()).containsOnlyKeys("HOT_ROLLED_COIL");
            assertThat(one.availability()).containsOnlyKeys("HOT_ROLLED_COIL");
        }

        @Test
        void selectingProductsInvolvesOnlyTheirCategories() {
            AdmittedQuery query = admit(MILL, Shapes.query().rows("PRODUCT")
                    .filter("PRODUCT", String.valueOf(WIRE_ROD), String.valueOf(REBAR)));
            assertThat(query.products()).containsExactly(REBAR, WIRE_ROD);
            assertThat(query.categories()).containsExactly("CONSTRUCTION_STEEL");
            assertThat(query.singleProduct()).isEmpty();
        }

        /** PV-118：请求里指定范围外的大类，返回“无此品类”，和大类不存在时一模一样。 */
        @Test
        void categoryOutsideTheScopeLooksExactlyLikeOneThatDoesNotExist() {
            assertNoSuchCategory(MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "PIPE"));
            assertNoSuchCategory(MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "NO_SUCH_CATEGORY"));
            assertNoSuchCategory(MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "pipe; --"));
            // 范围内的和范围外的一起选，整个请求拒绝，不是悄悄去掉范围外的那个
            assertNoSuchCategory(MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "HOT_ROLLED_COIL", "PIPE"));
        }

        @Test
        void productOutsideTheScopeLooksExactlyLikeOneThatDoesNotExist() {
            assertNoSuchCategory(MILL, Shapes.query().rows("PRODUCT").filter("PRODUCT", String.valueOf(WELDED_PIPE)));
            assertNoSuchCategory(MILL, Shapes.query().rows("PRODUCT").filter("PRODUCT", "799999"));
            assertNoSuchCategory(MILL, Shapes.query().rows("PRODUCT").filter("PRODUCT", "abc"));
            assertNoSuchCategory(MILL, Shapes.query().rows("PRODUCT").filter("PRODUCT", "-700101"));
            assertNoSuchCategory(MILL, Shapes.query().rows("PRODUCT").filter("PRODUCT", "99999999999999999999"));
            assertNoSuchCategory(MILL, Shapes.query().rows("PRODUCT")
                    .filter("PRODUCT", String.valueOf(REBAR), String.valueOf(WELDED_PIPE)));
            // 选了范围内的大类，再点名范围外的品名
            assertNoSuchCategory(MILL, Shapes.query().rows("PRODUCT").filter("CATEGORY", "CONSTRUCTION_STEEL")
                    .filter("PRODUCT", String.valueOf(FASTENER)));
        }

        /** 范围外的请求记一笔；不存在的编码没有大类可记，不记。 */
        @Test
        void outOfScopeRequestIsRecordedOncePerCategory() {
            assertNoSuchCategory(MILL, Shapes.query().exit(QueryExit.EXPORT).rows("CATEGORY")
                    .filter("CATEGORY", "PIPE", "NO_SUCH_CATEGORY", "AUX_MATERIAL", "HOT_ROLLED_COIL"));
            assertThat(sink.records).containsExactly("9705001|U:9705101|EXPORT|AUX_MATERIAL",
                    "9705001|U:9705101|EXPORT|PIPE");

            sink.records.clear();
            assertNoSuchCategory(MILL, Shapes.query().exit(QueryExit.PULL_API).rows("PRODUCT")
                    .filter("PRODUCT", String.valueOf(WELDED_PIPE), String.valueOf(SEAMLESS_PIPE), "799999"));
            assertThat(sink.records).containsExactly("9705001|U:9705101|PULL_API|PIPE");

            sink.records.clear();
            assertNoSuchCategory(MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "NO_SUCH_CATEGORY"));
            assertThat(sink.records).isEmpty();

            admit(MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "HOT_ROLLED_COIL"));
            assertThat(sink.records).isEmpty();
        }

        @Test
        void failureToRecordDoesNotChangeTheRefusal() {
            sink.failing = true;
            assertNoSuchCategory(MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "PIPE"));
        }

        /** 形态不合要求的先拒绝（第 2 步在前），这时不去碰范围，也不记范围外请求。 */
        @Test
        void shapeIsCheckedBeforeScopeIsTouched() {
            assertRejected(MILL, Shapes.query().rows("ENTERPRISE").filter("CATEGORY", "PIPE"),
                    QueryRejectReason.ENTERPRISE_DIMENSION);
            assertRejected(MILL, Shapes.query().rows("PROVINCE").filter("PRODUCT", String.valueOf(WELDED_PIPE)),
                    QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
            assertThat(scopes.asked).isEmpty();
            assertThat(sink.records).isEmpty();
            assertThat(granularity.snapshots).isZero();
        }

        /**
         * 要对着大类配置判断的规则排在范围之后：对范围外的大类，看不出它的配置。
         * 不锈钢只开放到品名（查材质会被拒绝），但对看不到不锈钢的厂家，结果只能是“无此品类”。
         */
        @Test
        void configurationOfAnOutOfScopeCategoryIsNotObservable() {
            Shapes byMaterial = Shapes.query().rows("MATERIAL").filter("PRODUCT", String.valueOf(STAINLESS_PLATE));
            assertNoSuchCategory(MILL, byMaterial);
            assertRejected(WIDE_MILL, Shapes.query().rows("MATERIAL")
                    .filter("PRODUCT", String.valueOf(STAINLESS_PLATE)), QueryRejectReason.SPEC_LEVEL_NOT_OPEN);
        }

        @Test
        void subjectWithoutAnyVisibleCategoryGetsNothing() {
            assertThatThrownBy(() -> admit(UNQUALIFIED, Shapes.query().rows("CATEGORY")))
                    .isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
            assertThatThrownBy(() -> admit(new QuerySubject(9705999L, "U:1"), Shapes.query().rows("CATEGORY")))
                    .isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
            // 点名任何大类，存在不存在都是“无此品类”
            assertNoSuchCategory(UNQUALIFIED, Shapes.query().rows("CATEGORY").filter("CATEGORY", "PIPE"));
            assertNoSuchCategory(UNQUALIFIED, Shapes.query().rows("CATEGORY").filter("CATEGORY", "NO_SUCH_CATEGORY"));
            assertThat(pools.asked).isEmpty();
        }

        /** 没有接可见范围来源的应用用默认的：什么都看不到。 */
        @Test
        void defaultScopeSourceShowsNothing() {
            QueryAdmission closed = new QueryAdmission(VisibleScopeSource.NONE, pools, sink, directory, granularity,
                    params, AdmissionFixtures.clock());
            assertThatThrownBy(() -> closed.admit(MILL, Shapes.query().rows("CATEGORY").request()))
                    .isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
        }

        @Test
        void qualificationForACategoryThatNoLongerExistsIsIgnored() {
            scopes.byEnterprise.put(9705040L, Set.of("PIPE", "REMOVED_CATEGORY"));
            AdmittedQuery query = admit(new QuerySubject(9705040L, "U:1"), Shapes.query().rows("CATEGORY"));
            assertThat(query.visibleCategories()).containsExactly("PIPE");
            assertThat(query.categories()).containsExactly("PIPE");
        }

        @Test
        void selectedProductMustBelongToTheSelectedCategory() {
            assertRejected(MILL, Shapes.query().rows("PRODUCT").filter("CATEGORY", "HOT_ROLLED_COIL")
                    .filter("PRODUCT", String.valueOf(REBAR)), QueryRejectReason.PRODUCT_OUTSIDE_SELECTED_CATEGORY);
            assertThat(admit(MILL, Shapes.query().rows("PRODUCT").filter("CATEGORY", "HOT_ROLLED_COIL")
                    .filter("PRODUCT", String.valueOf(HOT_COIL))).categories()).containsExactly("HOT_ROLLED_COIL");
        }

        @Test
        void manyProductsAreLookedUpWithOneReadOfTheTree() {
            admit(MILL, Shapes.query().rows("PRODUCT").filter("PRODUCT", String.valueOf(REBAR)));
            assertThat(directory.productCalls).isEqualTo(1);
            assertThat(directory.treeCalls).isZero();

            admit(MILL, Shapes.query().rows("PRODUCT").filter("PRODUCT", String.valueOf(REBAR),
                    String.valueOf(WIRE_ROD), String.valueOf(HOT_COIL), "700199"));
            assertThat(directory.productCalls).isEqualTo(1);
            assertThat(directory.treeCalls).isEqualTo(1);

            assertNoSuchCategory(MILL, Shapes.query().rows("PRODUCT").filter("PRODUCT", String.valueOf(REBAR),
                    String.valueOf(WIRE_ROD), String.valueOf(HOT_COIL), String.valueOf(WELDED_PIPE)));
            assertNoSuchCategory(MILL, Shapes.query().rows("PRODUCT").filter("PRODUCT", String.valueOf(REBAR),
                    String.valueOf(WIRE_ROD), String.valueOf(HOT_COIL), "799999"));
        }
    }

    // ================= 第 5 步：品类有效池 =================

    @Nested
    class CategoryPool {

        private final Shapes november = Shapes.query().rows("CATEGORY").range("2026-11-01", "2026-11-30");

        @Test
        void poolOfAtLeastNMinMakesTheCategoryAvailable() {
            pools.flat.put("CONSTRUCTION_STEEL", 20);
            pools.flat.put("HOT_ROLLED_COIL", 19);
            AdmittedQuery query = admit(MILL, november);

            CategoryAvailability enough = query.availability("CONSTRUCTION_STEEL");
            assertThat(enough.availableThroughout()).isTrue();
            assertThat(enough.segments()).containsExactly(new CategoryAvailability.Segment(
                    new DateSpan(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30")), true, 0));

            // 不足的大类在该日期不返回数据，差几家可以告诉厂家；别的大类不受影响
            CategoryAvailability short1 = query.availability("HOT_ROLLED_COIL");
            assertThat(short1.unavailableThroughout()).isTrue();
            assertThat(short1.availableSpans()).isEmpty();
            assertThat(short1.segments().get(0).shortfall()).isEqualTo(1);
            assertThat(short1.availableOn(LocalDate.parse("2026-11-15"))).isFalse();
            assertThat(enough.availableOn(LocalDate.parse("2026-11-15"))).isTrue();
        }

        /** 每个资格大类判一次，只问这次查询涉及的大类。 */
        @Test
        void eachInvolvedCategoryIsJudgedOnce() {
            admit(MILL, november);
            assertThat(pools.asked).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
            pools.asked.clear();
            admit(MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "HOT_ROLLED_COIL"));
            assertThat(pools.asked).containsExactly("HOT_ROLLED_COIL");
        }

        /** N_min 取自参数中心：把它改成 30，25 家就不够了。 */
        @Test
        void thresholdIsReadFromTheParameterCentre() {
            assertThat(admit(MILL, november).availability("CONSTRUCTION_STEEL").availableThroughout()).isTrue();
            params.set(PlatformParams.DISCLOSURE_N_MIN, "30", 1);
            AdmittedQuery query = admit(MILL, november);
            assertThat(query.availability("CONSTRUCTION_STEEL").unavailableThroughout()).isTrue();
            assertThat(query.availability("CONSTRUCTION_STEEL").segments().get(0).shortfall()).isEqualTo(5);
            assertThat(query.disclosureParams().nMin()).isEqualTo(30);
        }

        /** 家数按业务日期算：同一个范围里有的日期够、有的不够。 */
        @Test
        void availabilityIsPerBusinessDate() {
            pools.fixed.put("CONSTRUCTION_STEEL", List.of(
                    new CategoryPoolSource.PoolCount(span("2026-11-16", "2026-11-30"), 22),
                    new CategoryPoolSource.PoolCount(span("2026-11-01", "2026-11-15"), 18)));
            CategoryAvailability availability = admit(MILL, november).availability("CONSTRUCTION_STEEL");

            assertThat(availability.segments()).containsExactly(
                    new CategoryAvailability.Segment(span("2026-11-01", "2026-11-15"), false, 2),
                    new CategoryAvailability.Segment(span("2026-11-16", "2026-11-30"), true, 0));
            assertThat(availability.availableSpans()).containsExactly(span("2026-11-16", "2026-11-30"));
            assertThat(availability.availableOn(LocalDate.parse("2026-11-15"))).isFalse();
            assertThat(availability.availableOn(LocalDate.parse("2026-11-16"))).isTrue();
            assertThat(availability.availableOn(LocalDate.parse("2026-12-01"))).isFalse();
            assertThat(availability.availableThroughout()).isFalse();
            assertThat(availability.unavailableThroughout()).isFalse();
        }

        /** 来源没有说到的日期按“不知道”处理：不返回数据，也不知道差几家。 */
        @Test
        void datesTheSourceDoesNotCoverAreUnavailable() {
            pools.fixed.put("CONSTRUCTION_STEEL", List.of(
                    new CategoryPoolSource.PoolCount(span("2026-11-11", "2026-11-20"), 40)));
            CategoryAvailability availability = admit(MILL, november).availability("CONSTRUCTION_STEEL");

            assertThat(availability.segments()).containsExactly(
                    new CategoryAvailability.Segment(span("2026-11-01", "2026-11-10"), false, null),
                    new CategoryAvailability.Segment(span("2026-11-11", "2026-11-20"), true, 0),
                    new CategoryAvailability.Segment(span("2026-11-21", "2026-11-30"), false, null));
            assertThat(availability.segments().get(0).known()).isFalse();
        }

        /** 来源给的日期段重叠或者超出范围：不知道哪个数对，整个大类不返回数据。 */
        @Test
        void inconsistentAnswerFromTheSourceMakesTheCategoryUnavailable() {
            pools.fixed.put("CONSTRUCTION_STEEL", List.of(
                    new CategoryPoolSource.PoolCount(span("2026-11-01", "2026-11-20"), 40),
                    new CategoryPoolSource.PoolCount(span("2026-11-20", "2026-11-30"), 40)));
            assertThat(admit(MILL, november).availability("CONSTRUCTION_STEEL").segments()).containsExactly(
                    new CategoryAvailability.Segment(span("2026-11-01", "2026-11-30"), false, null));

            pools.fixed.put("CONSTRUCTION_STEEL", List.of(
                    new CategoryPoolSource.PoolCount(span("2026-10-01", "2026-11-30"), 40)));
            assertThat(admit(MILL, november).availability("CONSTRUCTION_STEEL").unavailableThroughout()).isTrue();

            pools.fixed.put("CONSTRUCTION_STEEL", List.of(
                    new CategoryPoolSource.PoolCount(span("2026-11-01", "2026-12-31"), 40)));
            assertThat(admit(MILL, november).availability("CONSTRUCTION_STEEL").unavailableThroughout()).isTrue();
        }

        /** 现在的默认实现（T-M3-11 做完以前）：没有来源，一律按不足处理，不返回数据。 */
        @Test
        void defaultPoolSourceReturnsNoDataForAnyCategory() {
            QueryAdmission withoutPools = new QueryAdmission(scopes, CategoryPoolSource.UNAVAILABLE, sink, directory,
                    granularity, params, AdmissionFixtures.clock());
            AdmittedQuery query = withoutPools.admit(MILL, november.request());

            assertThat(query.categories()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
            for (String code : query.categories()) {
                CategoryAvailability availability = query.availability(code);
                assertThat(availability.unavailableThroughout()).as(code).isTrue();
                assertThat(availability.availableSpans()).as(code).isEmpty();
                assertThat(availability.segments()).as(code).containsExactly(
                        new CategoryAvailability.Segment(span("2026-11-01", "2026-11-30"), false, null));
            }
        }

        @Test
        void availabilityOfACategoryNotInvolvedCannotBeAsked() {
            AdmittedQuery query = admit(MILL, november);
            assertThatThrownBy(() -> query.availability("PIPE")).isInstanceOf(IllegalArgumentException.class);
        }
    }

    // ================= 参数、修订号 =================

    @Nested
    class Parameters {

        /** 需求 21.21：上卷保留成员数从参数中心读，取值 3。 */
        @Test
        void rollupMinStandaloneComesFromTheParameterCentreAndIsThree() {
            AdmittedQuery query = admit(MILL, Shapes.query().rows("CATEGORY"));
            assertThat(PlatformParams.DISCLOSURE_ROLLUP_MIN_STANDALONE.defaultValue()).isEqualTo("3");
            assertThat(query.rollupParams().minStandaloneMembers()).isEqualTo(3);
            assertThat(query.rollupParams().disclosure()).isEqualTo(query.disclosureParams());

            params.set(PlatformParams.DISCLOSURE_ROLLUP_MIN_STANDALONE, "4", 1);
            assertThat(admit(MILL, Shapes.query().rows("CATEGORY")).rollupParams().minStandaloneMembers())
                    .isEqualTo(4);
        }

        /** 披露门槛的九个字段都取自参数中心登记的参数，这里没有另一套默认值。 */
        @Test
        void disclosureThresholdsAreTheRegisteredParameters() {
            var disclosure = admit(MILL, Shapes.query().rows("CATEGORY")).disclosureParams();
            assertThat(disclosure.nMin()).isEqualTo(20);
            assertThat(disclosure.k()).isEqualTo(5);
            assertThat(disclosure.dominance1Percent()).isEqualTo(50);
            assertThat(disclosure.dominance2Percent()).isEqualTo(80);
            assertThat(disclosure.tonnageRounding()).isEqualTo("1");
            assertThat(disclosure.contributorBands()).containsExactly(5, 10, 20, 50);
            assertThat(disclosure.kPrice()).isEqualTo(8);
            assertThat(disclosure.priceDominance1Percent())
                    .isEqualTo(Integer.parseInt(PlatformParams.PRICE_DOMINANCE_1.defaultValue()));
            assertThat(disclosure.priceDominance2Percent())
                    .isEqualTo(Integer.parseInt(PlatformParams.PRICE_DOMINANCE_2.defaultValue()));

            params.set(PlatformParams.DISCLOSURE_K, "7", 1);
            params.set(PlatformParams.DISCLOSURE_DOMINANCE_1, "40", 1);
            var changed = admit(MILL, Shapes.query().rows("CATEGORY")).disclosureParams();
            assertThat(changed.k()).isEqualTo(7);
            assertThat(changed.dominance1Percent()).isEqualTo(40);
        }

        /** 读不到就是读不到：不拿默认值顶替（5820）。 */
        @Test
        void unreadableParameterIsNotReplacedByADefault() {
            params.unreadable(PlatformParams.DISCLOSURE_ROLLUP_MIN_STANDALONE);
            assertThatThrownBy(() -> admit(MILL, Shapes.query().rows("CATEGORY")))
                    .isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(ParamErrorCode.PARAMS_UNAVAILABLE));

            params = new FakeParams();
            params.unreadable(PlatformParams.DISCLOSURE_N_MIN);
            admission = new QueryAdmission(scopes, pools, sink, directory, granularity, params,
                    AdmissionFixtures.clock());
            assertThatThrownBy(() -> admit(MILL, Shapes.query().rows("CATEGORY")))
                    .isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(ParamErrorCode.PARAMS_UNAVAILABLE));
        }

        @Test
        void unreadableGranularityIsNotReplacedByADefault() {
            DisclosureGranularityReader broken = new DisclosureGranularityReader() {
                @Override
                public DisclosureGranularitySnapshot snapshot() {
                    throw new BizException(ParamErrorCode.PARAMS_UNAVAILABLE);
                }

                @Override
                public DisclosureGranularitySnapshot fresh() {
                    return snapshot();
                }
            };
            QueryAdmission withBroken = new QueryAdmission(scopes, pools, sink, directory, broken, params,
                    AdmissionFixtures.clock());
            assertThatThrownBy(() -> withBroken.admit(MILL, Shapes.query().rows("CATEGORY").request()))
                    .isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(ParamErrorCode.PARAMS_UNAVAILABLE));
        }

        /** 修订号记进查询审计和缓存键：参数或者任何一个大类的披露粒度有新版本，键就变。 */
        @Test
        void revisionKeyChangesWithEitherRevision() {
            AdmittedQuery before = admit(MILL, Shapes.query().rows("CATEGORY"));
            assertThat(before.paramRevision()).isZero();
            assertThat(before.granularityRevision()).isZero();
            assertThat(before.revisionKey()).isEqualTo("p0g0");

            params.set(PlatformParams.DISCLOSURE_K, "6", 2);
            AdmittedQuery afterParam = admit(MILL, Shapes.query().rows("CATEGORY"));
            assertThat(afterParam.paramRevision()).isEqualTo(2);
            assertThat(afterParam.revisionKey()).isEqualTo("p2g0");

            // 别的大类的配置变了，键也变：修订号是整套配置的
            granularity.wholePeriod("PIPE", DisclosureWholePeriod.MONTH, 3);
            AdmittedQuery afterGranularity = admit(MILL, Shapes.query().rows("CATEGORY"));
            assertThat(afterGranularity.granularityRevision()).isEqualTo(3);
            assertThat(afterGranularity.revisionKey()).isEqualTo("p2g3");
        }
    }

    // ================= 第 2 步：查询形态，经过整个组件 =================

    @Nested
    class Shape {

        private Shapes bySpec() {
            return Shapes.query().rows("SPEC").filter("PRODUCT", String.valueOf(REBAR));
        }

        @Test
        void nationalSubProductQueryOverWholeFinishedPeriodsIsAdmitted() {
            AdmittedQuery query = admit(MILL, bySpec().range("2026-11-01", "2026-11-30"));
            assertThat(query.categories()).containsExactly("CONSTRUCTION_STEEL");
            assertThat(query.singleProduct()).contains(REBAR);
            assertThat(query.shape().usesSubProduct()).isTrue();
            // 跨多个整周期：逐个周期判定用的周期，按大类配置的那一级（旬）
            assertThat(query.judgementPeriods()).containsExactly(span("2026-11-01", "2026-11-10"),
                    span("2026-11-11", "2026-11-20"), span("2026-11-21", "2026-11-30"));
        }

        @Test
        void productLevelQueryHasNoJudgementPeriods() {
            assertThat(admit(MILL, Shapes.query().rows("PRODUCT").range("2026-11-03", "2026-12-03"))
                    .judgementPeriods()).isEmpty();
        }

        @Test
        void notProvidedDimensionsAndFilters() {
            assertRejected(MILL, Shapes.query().rows("ENTERPRISE"), QueryRejectReason.ENTERPRISE_DIMENSION);
            assertRejected(MILL, Shapes.query().filter("ENTERPRISE_ID", "9705001"),
                    QueryRejectReason.ENTERPRISE_DIMENSION);
            assertRejected(MILL, Shapes.query().filterMode("PROVINCE", "EXCLUDE", "320000"),
                    QueryRejectReason.EXCLUDE_FILTER);
            assertRejected(MILL, Shapes.query().rows("AGREEMENT_HOLDER"), QueryRejectReason.DRIVE_ATTRIBUTE_DIMENSION);
            assertRejected(MILL, Shapes.query().filter("TARGET_MET", "Y"), QueryRejectReason.DRIVE_ATTRIBUTE_DIMENSION);
            assertRejected(MILL, Shapes.query().cols("UPLOAD_GRANULARITY"),
                    QueryRejectReason.UPLOAD_GRANULARITY_DIMENSION);
            assertRejected(MILL, Shapes.query().rows("WAREHOUSE"), QueryRejectReason.UNKNOWN_DIMENSION);
        }

        /**
         * 需求 21.21：品名以下 × 省、市（临时限制）。披露粒度里的 subProductRegion 配到了地级市也不算数。
         * 表里留着的老配置读得出地级市；读取入口给的实际执行的值只能是全国（T-M4-24）。准入两个都不拿来当依据。
         */
        @Test
        void subProductWithProvinceOrCityIsRejectedWhateverTheConfigurationSays() {
            assertThat(granularity.snapshot().configured("CONSTRUCTION_STEEL").granularity().subProductRegion())
                    .isEqualTo(DisclosureSubProductRegion.CITY);
            assertThat(granularity.snapshot().effective("CONSTRUCTION_STEEL").subProductRegion())
                    .isEqualTo(DisclosureSubProductRegion.NATIONAL);
            assertRejected(MILL, bySpec().cols("PROVINCE"), QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
            assertRejected(MILL, bySpec().cols("CITY"), QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
            assertRejected(MILL, bySpec().filter("PROVINCE", "320000"),
                    QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
            assertRejected(MILL, Shapes.query().rows("PROVINCE").filter("SPEC", "20")
                    .filter("PRODUCT", String.valueOf(REBAR)), QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
            assertRejected(MILL, Shapes.query().rows("MATERIAL").cols("CITY")
                    .filter("PRODUCT", String.valueOf(REBAR)), QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
        }

        /** 需求 21.21：销售大区只到品名（定稿）。 */
        @Test
        void subProductWithSalesRegionIsRejected() {
            assertRejected(MILL, bySpec().cols("SALES_REGION"), QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION);
            assertRejected(MILL, bySpec().filter("SALES_REGION", "EAST"),
                    QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION);
            assertRejected(MILL, Shapes.query().rows("SALES_REGION").filter("MATERIAL", "HRB400E")
                    .filter("PRODUCT", String.valueOf(REBAR)), QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION);
        }

        /** 暂定（OQ-303、OQ-347）：品名 × 省、市、销售大区。 */
        @Test
        void productCrossedWithRegionIsRejectedForNow() {
            assertRejected(MILL, Shapes.query().rows("PROVINCE").cols("PRODUCT"),
                    QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
            assertRejected(MILL, Shapes.query().rows("CITY").filter("PRODUCT", String.valueOf(REBAR)),
                    QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
            assertRejected(MILL, Shapes.query().rows("SALES_REGION").cols("PRODUCT"),
                    QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
            assertRejected(MILL, Shapes.query().rows("PRODUCT").filter("PROVINCE", "320000"),
                    QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
        }

        /**
         * 暂定（OQ-412，平台加的临时限制）：只要用到省、地级市、销售大区，不管品类到哪一级，一律拒绝。
         * 这里是前三条没有说到的形态：大类 × 地区、不分品类的地区合计、只设地区条件。
         */
        @Test
        void anyProvinceCityOrSalesRegionIsRejectedForNow() {
            QueryRejectReason reason = QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL;
            for (String region : List.of("PROVINCE", "CITY", "SALES_REGION")) {
                // 不分品类，只按地区
                assertRejected(MILL, Shapes.query().rows(region), reason);
                assertRejected(MILL, Shapes.query().cols(region), reason);
                // 大类 × 地区
                assertRejected(MILL, Shapes.query().rows(region).cols("CATEGORY"), reason);
                assertRejected(MILL, Shapes.query().rows("CATEGORY").cols(region), reason);
                assertRejected(MILL, Shapes.query().rows(region).filter("CATEGORY", "CONSTRUCTION_STEEL"), reason);
                // 地区只设条件、不展开：按大类看、按时间看、只看合计
                assertRejected(MILL, Shapes.query().rows("CATEGORY").filter(region, "A"), reason);
                assertRejected(MILL, Shapes.query().rows("TIME").grain("MONTH").filter(region, "A"), reason);
                assertRejected(MILL, Shapes.query().rows("MEASURE").filter(region, "A", "B"), reason);
                // 地区 × 时间、地区 × 品牌
                assertRejected(MILL, Shapes.query().rows(region).cols("TIME").grain("MONTH"), reason);
                assertRejected(MILL, Shapes.query().rows(region).cols("BRAND"), reason);
                // 和全国放在一起也不行
                assertRejected(MILL, Shapes.query().rows("NATION").cols(region), reason);
            }
            // 被拒绝的时候还没有去读可见范围、有效池
            assertThat(scopes.asked).isEmpty();
            assertThat(pools.asked).isEmpty();
        }

        /** 这条暂定规则在的期间，还能出的只有全国的数：不带地区，或者地区是全国。 */
        @Test
        void whatStaysOpen() {
            assertThat(admit(MILL, Shapes.query().rows("CATEGORY")).categories()).hasSize(2);
            assertThat(admit(MILL, Shapes.query().rows("CATEGORY").cols("NATION")).categories()).hasSize(2);
            assertThat(admit(MILL, Shapes.query().rows("NATION")).categories()).hasSize(2);
            assertThat(admit(MILL, Shapes.query().rows("CATEGORY").cols("TIME").grain("DAY")).categories())
                    .hasSize(2);
            assertThat(admit(MILL, Shapes.query().rows("TIME").grain("MONTH")).categories()).hasSize(2);
            assertThat(admit(MILL, Shapes.query().rows("BRAND").filter("CATEGORY", "CONSTRUCTION_STEEL"))
                    .categories()).containsExactly("CONSTRUCTION_STEEL");
            assertThat(admit(MILL, Shapes.query().rows("PRODUCT").cols("TIME").grain("DAY")).categories())
                    .hasSize(2);
            assertThat(admit(MILL, Shapes.query().rows("PRODUCT").cols("NATION")).categories()).hasSize(2);
        }

        /** PV-133：整周期校验；取哪一级读该大类的配置。 */
        @Test
        void wholePeriodIsRequiredBelowProductAndItsLevelIsReadPerCategory() {
            assertRejected(MILL, bySpec().range("2026-11-01", "2026-11-23"), QueryRejectReason.WHOLE_PERIOD_REQUIRED);
            assertRejected(MILL, bySpec().range("2026-11-02", "2026-11-10"), QueryRejectReason.WHOLE_PERIOD_REQUIRED);
            // V0.14：材质一级也算品名以下
            assertRejected(MILL, Shapes.query().rows("MATERIAL").filter("PRODUCT", String.valueOf(REBAR))
                    .range("2026-11-01", "2026-11-23"), QueryRejectReason.WHOLE_PERIOD_REQUIRED);
            assertRejected(MILL, Shapes.query().rows("TIME").grain("MONTH").filter("MATERIAL", "HRB400E")
                    .filter("PRODUCT", String.valueOf(REBAR)).range("2026-11-01", "2026-11-23"),
                    QueryRejectReason.WHOLE_PERIOD_REQUIRED);
            // 不提供周，也不提供日
            assertRejected(MILL, bySpec().cols("TIME").grain("WEEK").range("2026-11-01", "2026-11-30"),
                    QueryRejectReason.WHOLE_PERIOD_TIME_GRAIN);
            assertRejected(MILL, bySpec().cols("TIME").grain("DAY").range("2026-11-01", "2026-11-30"),
                    QueryRejectReason.WHOLE_PERIOD_TIME_GRAIN);

            // 同一个范围（一个整旬）：建筑钢材配的是旬，可以；把热轧板卷配成月，热轧板卷的就不行
            granularity.wholePeriod("HOT_ROLLED_COIL", DisclosureWholePeriod.MONTH, 1);
            assertThat(admit(MILL, bySpec().range("2026-11-11", "2026-11-20")).judgementPeriods()).hasSize(1);
            Shapes coilByThickness = Shapes.query().rows("THICKNESS").filter("PRODUCT", String.valueOf(HOT_COIL));
            assertRejected(MILL, coilByThickness.range("2026-11-11", "2026-11-20"),
                    QueryRejectReason.WHOLE_PERIOD_REQUIRED);
            assertThat(admit(MILL, Shapes.query().rows("THICKNESS").filter("PRODUCT", String.valueOf(HOT_COIL))
                    .range("2026-10-01", "2026-11-30")).judgementPeriods())
                    .containsExactly(span("2026-10-01", "2026-10-31"), span("2026-11-01", "2026-11-30"));
        }

        /** PV-133 第 3 点（推断）：当期未结束的周期不接受。今天是 2026-12-03。 */
        @Test
        void unfinishedPeriodIsRejectedBelowProduct() {
            assertRejected(MILL, bySpec().range("2026-12-01", "2026-12-10"), QueryRejectReason.PERIOD_NOT_FINISHED);
            assertRejected(MILL, bySpec().range("2026-11-01", "2026-12-31"), QueryRejectReason.PERIOD_NOT_FINISHED);
            assertThat(admit(MILL, bySpec().range("2026-11-21", "2026-11-30")).judgementPeriods()).hasSize(1);
        }

        @Test
        void specLevelFollowsTheCategoryAndTheProductDepth() {
            // 特钢开放到材质
            assertThat(admit(WIDE_MILL, Shapes.query().rows("MATERIAL")
                    .filter("PRODUCT", String.valueOf(SPECIAL_BAR))).singleProduct()).contains(SPECIAL_BAR);
            assertRejected(WIDE_MILL, Shapes.query().rows("SPEC").filter("PRODUCT", String.valueOf(SPECIAL_BAR)),
                    QueryRejectReason.SPEC_LEVEL_NOT_OPEN);
            // 无缝管的标准化深度只到 L3
            assertRejected(PIPE_MILL, Shapes.query().rows("WALL_THICKNESS")
                    .filter("PRODUCT", String.valueOf(SEAMLESS_PIPE)), QueryRejectReason.SPEC_LEVEL_BEYOND_DEPTH);
            assertThat(admit(PIPE_MILL, Shapes.query().rows("WALL_THICKNESS")
                    .filter("PRODUCT", String.valueOf(WELDED_PIPE))).singleProduct()).contains(WELDED_PIPE);
            // “其他品名”归口
            assertRejected(MILL, Shapes.query().rows("MATERIAL").filter("PRODUCT", "700199"),
                    QueryRejectReason.SPEC_LEVEL_BEYOND_DEPTH);
            // 板材没有壁厚
            assertRejected(MILL, Shapes.query().rows("WALL_THICKNESS").filter("PRODUCT", String.valueOf(HOT_COIL)),
                    QueryRejectReason.DIMENSION_NOT_IN_TEMPLATE);
            assertRejected(MILL, Shapes.query().rows("SPEC"), QueryRejectReason.SUB_PRODUCT_NEEDS_SINGLE_PRODUCT);
        }

        /**
         * 第 2 步：时间不细于该品类开放的粒度。特钢、不锈钢到省、到旬。
         *
         * <p>“地区不细于该品类开放的粒度”（OpenRegionGrainRule）现在从准入的入口走不到：分地区的查询先被暂定规则
         * 整个拦掉了（OQ-412）。那条规则还在清单里，它自己的测试在 OpenGrainRulesTest；暂定规则拿掉以后它照旧起作用。
         * 这里原来按省、按地级市看的用例，改成断言被暂定规则拒绝；时间的用例把“按省”换成了“按大类”。
         */
        @Test
        void timeNotFinerThanWhatTheCategoryOpensAndRegionIsClosedAltogether() {
            Shapes special = Shapes.query().filter("CATEGORY", "SPECIAL_STEEL").range("2026-11-01", "2026-11-30");
            assertRejected(WIDE_MILL, special.rows("CITY"), QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
            assertRejected(WIDE_MILL, Shapes.query().filter("CATEGORY", "SPECIAL_STEEL").rows("PROVINCE")
                    .range("2026-11-01", "2026-11-30"), QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
            assertRejected(WIDE_MILL, Shapes.query().filter("CATEGORY", "SPECIAL_STEEL").rows("TIME").grain("DAY")
                    .range("2026-11-01", "2026-11-30"), QueryRejectReason.TIME_GRAIN_NOT_OPEN);
            assertRejected(WIDE_MILL, Shapes.query().filter("CATEGORY", "SPECIAL_STEEL").rows("CATEGORY")
                    .range("2026-11-01", "2026-11-23"), QueryRejectReason.TIME_RANGE_NOT_OPEN);
            assertRejected(WIDE_MILL, Shapes.query().filter("CATEGORY", "SPECIAL_STEEL").rows("CATEGORY")
                    .range("2026-12-01", "2026-12-10"), QueryRejectReason.TIME_RANGE_NOT_OPEN);
            assertThat(admit(WIDE_MILL, Shapes.query().filter("CATEGORY", "SPECIAL_STEEL").rows("CATEGORY")
                    .cols("TIME").grain("TEN_DAY").range("2026-11-01", "2026-11-30")).categories())
                    .containsExactly("SPECIAL_STEEL");
            // 没有点名大类时涉及全部可见大类：有一个只到旬，整个查询的时间就得照它来
            assertRejected(WIDE_MILL, Shapes.query().rows("CATEGORY").range("2026-11-03", "2026-11-23"),
                    QueryRejectReason.TIME_RANGE_NOT_OPEN);
            assertThat(admit(WIDE_MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "CONSTRUCTION_STEEL")
                    .range("2026-11-03", "2026-11-23")).categories()).containsExactly("CONSTRUCTION_STEEL");
            // 最细到地级市的大类，按地级市看现在也不行
            assertRejected(WIDE_MILL, Shapes.query().rows("CITY").filter("CATEGORY", "CONSTRUCTION_STEEL")
                    .range("2026-11-03", "2026-11-23"), QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
        }

        /** 实际执行的粒度取自读取入口：大类的配置变粗以后立刻按新的判断。 */
        @Test
        void usesTheGranularityInForceAtQueryTime() {
            Shapes byDay = Shapes.query().rows("TIME").grain("DAY").filter("CATEGORY", "HOT_ROLLED_COIL");
            assertThat(admit(MILL, byDay).granularities().get("HOT_ROLLED_COIL").finestTime())
                    .isEqualTo(DisclosureTimeGrain.DAY);
            granularity.set("HOT_ROLLED_COIL", DisclosureRegionGrain.CITY, DisclosureTimeGrain.TEN_DAY,
                    DisclosureSpecLevel.SPEC_BAND, DisclosureWholePeriod.TEN_DAY, 1);
            assertRejected(MILL, Shapes.query().rows("TIME").grain("DAY").filter("CATEGORY", "HOT_ROLLED_COIL"),
                    QueryRejectReason.TIME_GRAIN_NOT_OPEN);
        }
    }

    // ================= 各出口走同一处校验 =================

    /** 页面、导出、查询方案、定时发送、拉取接口：规则不因出口而异。 */
    @ParameterizedTest
    @EnumSource(QueryExit.class)
    void everyExitGetsTheSameAnswer(QueryExit exit) {
        List<Shapes> rejected = new ArrayList<>();
        rejected.add(Shapes.query().rows("ENTERPRISE"));
        rejected.add(Shapes.query().filterMode("PROVINCE", "EXCLUDE", "320000"));
        rejected.add(Shapes.query().rows("AGREEMENT_YEAR"));
        rejected.add(Shapes.query().rows("UPLOAD_GRANULARITY"));
        rejected.add(Shapes.query().rows("SPEC").cols("PROVINCE").filter("PRODUCT", String.valueOf(REBAR)));
        rejected.add(Shapes.query().rows("SPEC").cols("CITY").filter("PRODUCT", String.valueOf(REBAR)));
        rejected.add(Shapes.query().rows("SPEC").cols("SALES_REGION").filter("PRODUCT", String.valueOf(REBAR)));
        rejected.add(Shapes.query().rows("PRODUCT").cols("PROVINCE"));
        rejected.add(Shapes.query().rows("PRODUCT").cols("SALES_REGION"));
        rejected.add(Shapes.query().rows("PROVINCE").cols("CATEGORY"));
        rejected.add(Shapes.query().rows("CITY"));
        rejected.add(Shapes.query().rows("CATEGORY").filter("SALES_REGION", "EAST"));
        rejected.add(Shapes.query().rows("SPEC").filter("PRODUCT", String.valueOf(REBAR))
                .range("2026-11-01", "2026-11-23"));
        rejected.add(Shapes.query().rows("MATERIAL").filter("PRODUCT", String.valueOf(REBAR))
                .range("2026-11-05", "2026-11-30"));
        rejected.add(Shapes.query().rows("SPEC").filter("PRODUCT", String.valueOf(REBAR))
                .range("2026-12-01", "2026-12-10"));
        List<QueryRejectReason> expected = List.of(QueryRejectReason.ENTERPRISE_DIMENSION,
                QueryRejectReason.EXCLUDE_FILTER, QueryRejectReason.DRIVE_ATTRIBUTE_DIMENSION,
                QueryRejectReason.UPLOAD_GRANULARITY_DIMENSION, QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY,
                QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY, QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION,
                QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL, QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL,
                QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL, QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL,
                QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL,
                QueryRejectReason.WHOLE_PERIOD_REQUIRED, QueryRejectReason.WHOLE_PERIOD_REQUIRED,
                QueryRejectReason.PERIOD_NOT_FINISHED);
        for (int i = 0; i < rejected.size(); i++) {
            assertRejected(MILL, rejected.get(i).exit(exit), expected.get(i));
        }
        assertNoSuchCategory(MILL, Shapes.query().exit(exit).rows("CATEGORY").filter("CATEGORY", "PIPE"));

        AdmittedQuery admitted = admit(MILL, Shapes.query().exit(exit).rows("SPEC")
                .filter("PRODUCT", String.valueOf(REBAR)).range("2026-11-01", "2026-11-30"));
        assertThat(admitted.shape().exit()).isEqualTo(exit);
        assertThat(admitted.categories()).containsExactly("CONSTRUCTION_STEEL");
        assertThat(admitted.judgementPeriods()).hasSize(3);
        assertThat(admitted.rollupParams().minStandaloneMembers()).isEqualTo(3);
    }

    private static DateSpan span(String from, String to) {
        return new DateSpan(LocalDate.parse(from), LocalDate.parse(to));
    }
}
