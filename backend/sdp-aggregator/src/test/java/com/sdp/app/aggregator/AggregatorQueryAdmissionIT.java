package com.sdp.app.aggregator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.engine.admission.AdmittedQuery;
import com.sdp.engine.admission.CategoryPoolSource;
import com.sdp.engine.admission.DateSpan;
import com.sdp.engine.admission.LoggingOutOfScopeRequestSink;
import com.sdp.engine.admission.OutOfScopeRequestSink;
import com.sdp.engine.admission.QueryAdmission;
import com.sdp.engine.admission.QueryExit;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShapeRequest;
import com.sdp.engine.admission.QuerySubject;
import com.sdp.engine.admission.QueryTimeGrain;
import com.sdp.engine.admission.VisibleScopeSource;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 查询准入（T-M4-06）连真的 TiDB：真的品类树、真的平台参数、真的分品类披露粒度（都用聚合服务自己的数据库账号，只读正式的表，
 * 不写、不建表）。聚合服务是现在唯一同时装着引擎和披露粒度读取入口的应用。启动方式和冒烟测试一样，共用一个已经起好的应用。
 *
 * <p>可见范围在这个应用里没有来源（厂家资格在企业模块，聚合服务不引它）：应用自己的准入组件用默认的“什么都看不到”；
 * 要走通的用例另外建一个准入组件，范围用固定的替身，企业标识在 7N 线的号段（9705000 至 9709999）里。
 *
 * <p>期望不照抄种子的取值：别的线可能正在改披露粒度的配置，所以每个断言都先读此刻实际执行的值，再照它推该接受还是该拒绝。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class AggregatorQueryAdmissionIT {

    private static final QuerySubject MILL = new QuerySubject(9705001L, "U:9705101");
    private static final Set<String> SCOPE = Set.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "PIPE",
            "STAINLESS_STEEL", "SPECIAL_STEEL", "T_M4_06_REMOVED");

    /** 种子里的品名：螺纹钢（建筑钢材，建材模板）、焊管（管材，管材模板）。 */
    private static final long REBAR = 700101L;
    private static final long WELDED_PIPE = 700501L;

    @Autowired
    private ApplicationContext context;

    private QueryAdmission admission(CategoryPoolSource pools) {
        return new QueryAdmission(subject -> SCOPE, pools, new LoggingOutOfScopeRequestSink(),
                context.getBean(CategoryDirectory.class), context.getBean(DisclosureGranularityReader.class),
                context.getBean(ParamReader.class), Clock.system(QueryAdmission.ZONE));
    }

    private static QueryShapeRequest request(List<String> rows, List<String> cols, LocalDate from, LocalDate to,
                                             String grain, QueryShapeRequest.Filter... filters) {
        return new QueryShapeRequest(QueryExit.MULTI_DIM_QUERY, rows, cols, Arrays.asList(filters), from, to, grain);
    }

    private static QueryShapeRequest.Filter product(long id) {
        return QueryShapeRequest.Filter.include("PRODUCT", String.valueOf(id));
    }

    private static QueryShapeRequest.Filter category(String code) {
        return QueryShapeRequest.Filter.include("CATEGORY", code);
    }

    /** 今天以前最近一个已经结束的整周期。 */
    private static DateSpan lastFinished(QueryTimeGrain period) {
        LocalDate today = LocalDate.now(QueryAdmission.ZONE);
        LocalDate end = period.periodStart(today).minusDays(1);
        return new DateSpan(period.periodStart(end), end);
    }

    @Test
    void 应用里有准入组件_默认什么都看不到_有效池没有来源() {
        QueryAdmission wired = context.getBean(QueryAdmission.class);
        assertThat(context.getBean(VisibleScopeSource.class)).isSameAs(VisibleScopeSource.NONE);
        assertThat(context.getBean(CategoryPoolSource.class)).isSameAs(CategoryPoolSource.UNAVAILABLE);
        assertThat(context.getBean(OutOfScopeRequestSink.class)).isInstanceOf(LoggingOutOfScopeRequestSink.class);

        DateSpan month = lastFinished(QueryTimeGrain.MONTH);
        assertThatThrownBy(() -> wired.admit(MILL, request(List.of("CATEGORY"), List.of(), month.from(), month.to(),
                null))).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> wired.admit(MILL, request(List.of("CATEGORY"), List.of(), month.from(), month.to(),
                null, category("PIPE")))).isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo(QueryAdmission.NO_SUCH_CATEGORY);
                });
    }

    @Test
    void 真的品类树_范围只含存在的大类_范围外和不存在一模一样() {
        QueryAdmission admission = admission(CategoryPoolSource.UNAVAILABLE);
        DateSpan year = lastFinished(QueryTimeGrain.YEAR);
        AdmittedQuery all = admission.admit(MILL, request(List.of("CATEGORY"), List.of(), year.from(), year.to(),
                null));

        // 资格里登记着、品类树里已经没有的大类不算
        assertThat(all.visibleCategories()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "PIPE",
                "SPECIAL_STEEL", "STAINLESS_STEEL");
        assertThat(all.categories()).containsExactlyElementsOf(all.visibleCategories());

        for (QueryShapeRequest.Filter outside : List.of(category("AUX_MATERIAL"), category("T_M4_06_NO_SUCH"),
                category("T_M4_06_REMOVED"), product(799999L), QueryShapeRequest.Filter.include("PRODUCT", "x"))) {
            assertThatThrownBy(() -> admission.admit(MILL, request(List.of("CATEGORY"), List.of(), year.from(),
                    year.to(), null, outside))).isExactlyInstanceOf(BizException.class)
                    .isInstanceOfSatisfying(BizException.class, e -> {
                        assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
                        assertThat(e.getMessage()).isEqualTo(QueryAdmission.NO_SUCH_CATEGORY);
                    });
        }

        // 品名带出它的大类；多于三个品名时一次读整棵树，结果一样
        AdmittedQuery rebar = admission.admit(MILL, request(List.of("PRODUCT"), List.of(), year.from(), year.to(),
                null, product(REBAR)));
        assertThat(rebar.categories()).containsExactly("CONSTRUCTION_STEEL");
        assertThat(rebar.singleProduct()).contains(REBAR);
        AdmittedQuery several = admission.admit(MILL, request(List.of("PRODUCT"), List.of(), year.from(), year.to(),
                null, QueryShapeRequest.Filter.include("PRODUCT", "700101", "700102", "700501", "700502")));
        assertThat(several.categories()).containsExactly("CONSTRUCTION_STEEL", "PIPE");
        assertThat(several.products()).containsExactly(700101L, 700102L, 700501L, 700502L);
    }

    @Test
    void 真的参数_门槛和上卷保留成员数取自参数中心此刻生效的值() {
        ParamSnapshot snapshot = context.getBean(ParamReader.class).fresh();
        DisclosureGranularitySnapshot granularity = context.getBean(DisclosureGranularityReader.class).fresh();
        DateSpan year = lastFinished(QueryTimeGrain.YEAR);
        AdmittedQuery query = admission(CategoryPoolSource.UNAVAILABLE).admit(MILL,
                request(List.of("CATEGORY"), List.of(), year.from(), year.to(), null, category("PIPE")));

        assertThat(query.rollupParams().minStandaloneMembers())
                .isEqualTo(snapshot.intValue(PlatformParams.DISCLOSURE_ROLLUP_MIN_STANDALONE));
        assertThat(query.disclosureParams().nMin()).isEqualTo(snapshot.intValue(PlatformParams.DISCLOSURE_N_MIN));
        assertThat(query.disclosureParams().k()).isEqualTo(snapshot.intValue(PlatformParams.DISCLOSURE_K));
        assertThat(query.disclosureParams().dominance1Percent())
                .isEqualTo(snapshot.intValue(PlatformParams.DISCLOSURE_DOMINANCE_1));
        assertThat(query.disclosureParams().dominance2Percent())
                .isEqualTo(snapshot.intValue(PlatformParams.DISCLOSURE_DOMINANCE_2));
        assertThat(query.disclosureParams().kPrice()).isEqualTo(snapshot.intValue(PlatformParams.PRICE_K));
        assertThat(query.paramRevision()).isEqualTo(snapshot.revision());
        assertThat(query.granularityRevision()).isEqualTo(granularity.revision());
        assertThat(query.revisionKey()).isEqualTo("p" + snapshot.revision() + "g" + granularity.revision());
        assertThat(query.granularities().get("PIPE")).isEqualTo(granularity.effective("PIPE"));
    }

    @Test
    void 真的披露粒度_整周期取哪一级读大类此刻的配置() {
        QueryAdmission admission = admission(CategoryPoolSource.UNAVAILABLE);
        DisclosureGranularitySnapshot snapshot = context.getBean(DisclosureGranularityReader.class).snapshot();

        for (long productId : List.of(REBAR, WELDED_PIPE)) {
            CategoryDirectory.ProductInfo info = context.getBean(CategoryDirectory.class).product(productId)
                    .orElseThrow();
            DisclosureGranularity granularity = snapshot.effective(info.category().code());
            QueryTimeGrain period = QueryTimeGrain.of(granularity.wholePeriod());
            DateSpan whole = lastFinished(period);
            QueryShapeRequest byMaterial = request(List.of("MATERIAL"), List.of(), whole.from(), whole.to(), null,
                    product(productId));

            boolean materialOpen = !DisclosureSpecLevel.MATERIAL.finerThan(granularity.specLevel())
                    && info.product().depth() >= DisclosureSpecLevel.MATERIAL.depth();
            boolean rangeOpen = granularity.finestTime() == DisclosureTimeGrain.DAY
                    || (QueryTimeGrain.of(granularity.finestTime()).startsPeriod(whole.from())
                    && QueryTimeGrain.of(granularity.finestTime()).endsPeriod(whole.to()));
            if (materialOpen && rangeOpen) {
                AdmittedQuery query = admission.admit(MILL, byMaterial);
                assertThat(query.judgementPeriods()).as("品名 %s", productId).containsExactly(whole);
                assertThat(query.categories()).containsExactly(info.category().code());

                // 起点往后挪一天、终点往前挪一天，都不再是整周期
                assertRejected(() -> admission.admit(MILL, request(List.of("MATERIAL"), List.of(),
                        whole.from().plusDays(1), whole.to(), null, product(productId))),
                        QueryRejectReason.WHOLE_PERIOD_REQUIRED);
                assertRejected(() -> admission.admit(MILL, request(List.of("MATERIAL"), List.of(), whole.from(),
                        whole.to().minusDays(1), null, product(productId))), QueryRejectReason.WHOLE_PERIOD_REQUIRED);
                // 当期没有结束
                LocalDate today = LocalDate.now(QueryAdmission.ZONE);
                assertRejected(() -> admission.admit(MILL, request(List.of("MATERIAL"), List.of(),
                        period.periodStart(today), period.periodEnd(today), null, product(productId))),
                        QueryRejectReason.PERIOD_NOT_FINISHED);
            } else if (!materialOpen) {
                assertThatThrownBy(() -> admission.admit(MILL, byMaterial))
                        .isInstanceOf(QueryRejectedException.class);
            }

            // 不管配置成什么：品名以下 × 省、市、销售大区一律拒绝；品名 × 地区暂时也拒绝
            assertRejected(() -> admission.admit(MILL, request(List.of("MATERIAL"), List.of("PROVINCE"),
                    whole.from(), whole.to(), null, product(productId))),
                    QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
            assertRejected(() -> admission.admit(MILL, request(List.of("SPEC"), List.of("CITY"), whole.from(),
                    whole.to(), null, product(productId))), QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
            assertRejected(() -> admission.admit(MILL, request(List.of("SPEC"), List.of("SALES_REGION"),
                    whole.from(), whole.to(), null, product(productId))),
                    QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION);
            assertRejected(() -> admission.admit(MILL, request(List.of("PROVINCE"), List.of(), whole.from(),
                    whole.to(), null, product(productId))), QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
        }
    }

    /**
     * 分地区的现在一律不提供（暂定，OQ-412）：不管这个大类的披露粒度配到省还是配到地级市，按省、按地级市、
     * 按销售大区看都被拒绝，原因是暂定规则的那一个，不是“该品类不开放这个粒度”。时间粒度照旧按大类的配置判断。
     */
    @Test
    void 真的披露粒度_分地区的不管配置成什么都暂不提供_时间粒度照大类的配置() {
        QueryAdmission admission = admission(CategoryPoolSource.UNAVAILABLE);
        DisclosureGranularitySnapshot snapshot = context.getBean(DisclosureGranularityReader.class).snapshot();
        DateSpan year = lastFinished(QueryTimeGrain.YEAR);
        int checkedRegion = 0;
        for (String code : List.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "PIPE", "SPECIAL_STEEL",
                "STAINLESS_STEEL")) {
            DisclosureGranularity granularity = snapshot.effective(code);
            for (String region : List.of("PROVINCE", "CITY", "SALES_REGION")) {
                assertRejected(() -> admission.admit(MILL, request(List.of(region), List.of(), year.from(),
                        year.to(), null, category(code))), QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
                assertRejected(() -> admission.admit(MILL, request(List.of("CATEGORY"), List.of(region),
                        year.from(), year.to(), null, category(code))),
                        QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
                assertRejected(() -> admission.admit(MILL, request(List.of("CATEGORY"), List.of(), year.from(),
                        year.to(), null, category(code), QueryShapeRequest.Filter.include(region, "A"))),
                        QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
            }
            // 全国的照常
            assertThat(admission.admit(MILL, request(List.of("CATEGORY"), List.of("NATION"), year.from(),
                    year.to(), null, category(code))).categories()).containsExactly(code);
            checkedRegion++;

            QueryShapeRequest byDay = request(List.of("TIME"), List.of(), year.from(), year.to(), "DAY",
                    category(code));
            if (granularity.finestTime() == DisclosureTimeGrain.DAY) {
                assertThat(admission.admit(MILL, byDay).categories()).containsExactly(code);
            } else {
                assertRejected(() -> admission.admit(MILL, byDay), QueryRejectReason.TIME_GRAIN_NOT_OPEN);
            }
        }
        assertThat(checkedRegion).isEqualTo(5);
    }

    /** 暂定规则（OQ-412）从七个出口进来结果一样；不点名大类、不分品类的地区合计也一样；全国的不拦。 */
    @Test
    void 分省_分市_销售大区的数暂不提供_七个出口一样_全国的照常() {
        QueryAdmission admission = admission(CategoryPoolSource.UNAVAILABLE);
        DateSpan year = lastFinished(QueryTimeGrain.YEAR);
        for (QueryExit exit : QueryExit.values()) {
            for (String region : List.of("PROVINCE", "CITY", "SALES_REGION")) {
                List<QueryShapeRequest> refused = List.of(
                        new QueryShapeRequest(exit, List.of(region), List.of(), List.of(), year.from(), year.to(),
                                null),
                        new QueryShapeRequest(exit, List.of(region), List.of("CATEGORY"), List.of(), year.from(),
                                year.to(), null),
                        new QueryShapeRequest(exit, List.of("TIME"), List.of(region), List.of(), year.from(),
                                year.to(), "MONTH"),
                        new QueryShapeRequest(exit, List.of("CATEGORY"), List.of(),
                                List.of(QueryShapeRequest.Filter.include(region, "A")), year.from(), year.to(),
                                null));
                for (QueryShapeRequest request : refused) {
                    assertThatThrownBy(() -> admission.admit(MILL, request)).as("出口 %s，%s", exit, region)
                            .isInstanceOfSatisfying(QueryRejectedException.class, e -> {
                                assertThat(e.reason()).isEqualTo(QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
                                assertThat(e.errorCode().code()).isEqualTo(2003);
                                assertThat(e.getMessage()).isEqualTo("分省、分市、销售大区的数暂不提供");
                            });
                }
            }
            // 全国的表：大类 × 全国、品名 × 时间
            assertThat(admission.admit(MILL, new QueryShapeRequest(exit, List.of("CATEGORY"), List.of("NATION"),
                    List.of(), year.from(), year.to(), null)).categories()).hasSize(5);
            assertThat(admission.admit(MILL, new QueryShapeRequest(exit, List.of("PRODUCT"), List.of("TIME"),
                    List.of(), year.from(), year.to(), "YEAR")).categories()).hasSize(5);
        }
    }

    @Test
    void 品类有效池_每个资格大类各判一次_门槛是参数中心的N_min() {
        int nMin = context.getBean(ParamReader.class).snapshot().intValue(PlatformParams.DISCLOSURE_N_MIN);
        List<String> asked = new ArrayList<>();
        CategoryPoolSource pools = (subject, categoryCode, span) -> {
            asked.add(categoryCode);
            return switch (categoryCode) {
                case "CONSTRUCTION_STEEL" -> List.of(new CategoryPoolSource.PoolCount(span, nMin));
                case "PIPE" -> List.of(new CategoryPoolSource.PoolCount(span, nMin - 1));
                default -> List.of();
            };
        };
        DateSpan year = lastFinished(QueryTimeGrain.YEAR);
        AdmittedQuery query = admission(pools).admit(MILL, request(List.of("CATEGORY"), List.of(), year.from(),
                year.to(), null, QueryShapeRequest.Filter.include("CATEGORY", "CONSTRUCTION_STEEL", "PIPE",
                        "HOT_ROLLED_COIL")));

        assertThat(asked).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "PIPE");
        assertThat(query.availability("CONSTRUCTION_STEEL").availableThroughout()).isTrue();
        assertThat(query.availability("PIPE").unavailableThroughout()).isTrue();
        assertThat(query.availability("PIPE").segments().get(0).shortfall()).isEqualTo(1);
        assertThat(query.availability("HOT_ROLLED_COIL").unavailableThroughout()).isTrue();
        assertThat(query.availability("HOT_ROLLED_COIL").segments().get(0).known()).isFalse();
    }

    /** 性能自检：准入不读事实数据，一次是一两条品类树的查询加两份带缓存的配置。数字打印出来，记进任务记录。 */
    @Test
    void 性能自检_一次准入的耗时() {
        QueryAdmission admission = admission(CategoryPoolSource.UNAVAILABLE);
        DateSpan year = lastFinished(QueryTimeGrain.YEAR);
        QueryShapeRequest byCategory = request(List.of("CATEGORY", "TIME"), List.of("MEASURE"), year.from(),
                year.to(), "MONTH");
        QueryShapeRequest oneProduct = request(List.of("TIME"), List.of(), year.from(), year.to(), "MONTH",
                product(REBAR));
        QueryShapeRequest manyProducts = request(List.of("PRODUCT"), List.of(), year.from(), year.to(), null,
                QueryShapeRequest.Filter.include("PRODUCT", "700101", "700102", "700501", "700502"));
        QueryShapeRequest rejected = request(List.of("SPEC"), List.of("PROVINCE"), year.from(), year.to(), null,
                product(REBAR));

        for (int i = 0; i < 20; i++) {
            admission.admit(MILL, byCategory);
            admission.admit(MILL, oneProduct);
            admission.admit(MILL, manyProducts);
        }
        report("只选时间和大类（一次品类树查询）", measure(() -> admission.admit(MILL, byCategory)));
        report("选定一个品名（加一次品名查询）", measure(() -> admission.admit(MILL, oneProduct)));
        report("选了四个品名（加一次整棵树）", measure(() -> admission.admit(MILL, manyProducts)));
        long[] refused = measure(() -> {
            try {
                admission.admit(MILL, rejected);
            } catch (QueryRejectedException expected) {
                // 形态不合要求：不读库就拒绝
            }
        });
        report("形态不合要求直接拒绝（不读库）", refused);
        // 宽松的上限，只防退化成每次几十条查询；实测的数字见打印
        assertThat(measure(() -> admission.admit(MILL, byCategory))[1]).isLessThan(500_000_000L);
        assertThat(refused[1]).isLessThan(50_000_000L);
    }

    private static long[] measure(Runnable call) {
        int rounds = 200;
        long[] nanos = new long[rounds];
        for (int i = 0; i < rounds; i++) {
            long start = System.nanoTime();
            call.run();
            nanos[i] = System.nanoTime() - start;
        }
        Arrays.sort(nanos);
        return new long[] {nanos[rounds / 2], nanos[rounds * 95 / 100], nanos[rounds - 1]};
    }

    private static void report(String what, long[] stats) {
        System.out.printf("T-M4-06 性能自检 %s：200 次，中位 %.2f ms，95 分位 %.2f ms，最大 %.2f ms%n", what,
                stats[0] / 1e6, stats[1] / 1e6, stats[2] / 1e6);
    }

    private static void assertRejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                       QueryRejectReason reason) {
        assertThatThrownBy(call).isInstanceOfSatisfying(QueryRejectedException.class, e -> {
            assertThat(e.reason()).isEqualTo(reason);
            assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
        });
    }
}
