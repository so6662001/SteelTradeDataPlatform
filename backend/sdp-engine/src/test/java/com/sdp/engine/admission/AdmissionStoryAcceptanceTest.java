package com.sdp.engine.admission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.engine.admission.AdmissionFixtures.FakeDirectory;
import com.sdp.engine.admission.AdmissionFixtures.FakeGranularity;
import com.sdp.engine.admission.AdmissionFixtures.FakeParams;
import com.sdp.engine.admission.AdmissionFixtures.FakePools;
import com.sdp.engine.admission.AdmissionFixtures.FakeScopes;
import com.sdp.engine.admission.AdmissionFixtures.RecordingSink;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 用户故事 US-S07、US-U23、US-S16 里归准入（T-M4-06）的验收标准，一条一个测试，测试名带故事编号和第几条。
 * 细的情形在各条规则自己的测试和 QueryAdmissionTest 里；这里只把每一条指到一个看得见的用例上。
 *
 * <p>这三个故事里不归准入的几条，这里没有测试：
 * <ul>
 *   <li>US-S07 第 1、3、5 条（按范围过滤事实数据、范围外的数据不进合计和分母、按实际品类聚合）：查询执行器 T-M4-07。
 *       准入给出的是“可见范围”和“涉及的大类”两份清单，执行器照它过滤</li>
 *   <li>US-S07 第 6 条（范围变更后预聚合和缓存失效重建）：T-M1-09 和结果缓存（T-M4-07）</li>
 *   <li>US-U23 第 1、4 条（品类选择处的说明、菜单）：前端</li>
 *   <li>US-S16 第 4 条的“一个格子只要有一个周期不可见就不单独显示”：T-M4-07。准入只把范围拆成各个整周期交出去</li>
 * </ul>
 *
 * <p>固定的“今天”是 2026-12-03：12 月上旬、12 月、第四季度、2026 年都还没结束。
 */
class AdmissionStoryAcceptanceTest {

    /** 资格大类：建筑钢材、热轧板卷。 */
    private static final QuerySubject MILL = new QuerySubject(9705001L, "U:9705101");
    /** 资格大类：管材。 */
    private static final QuerySubject PIPE_MILL = new QuerySubject(9705021L, "U:9705121");

    private FakeGranularity granularity;
    private FakeScopes scopes;
    private FakePools pools;
    private RecordingSink sink;
    private QueryAdmission admission;

    @BeforeEach
    void setUp() {
        granularity = new FakeGranularity();
        scopes = new FakeScopes();
        pools = new FakePools().all(25);
        sink = new RecordingSink();
        admission = new QueryAdmission(scopes, pools, sink, new FakeDirectory(), granularity, new FakeParams(),
                AdmissionFixtures.clock());
    }

    private AdmittedQuery admit(QuerySubject subject, Shapes shapes) {
        return admission.admit(subject, shapes.request());
    }

    private void assertRejected(Shapes shapes, QueryRejectReason reason) {
        assertThatThrownBy(() -> admit(MILL, shapes)).isInstanceOfSatisfying(QueryRejectedException.class, e -> {
            assertThat(e.reason()).isEqualTo(reason);
            assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
        });
    }

    private void assertNoSuchCategory(QuerySubject subject, Shapes shapes) {
        assertThatThrownBy(() -> admit(subject, shapes)).isExactlyInstanceOf(BizException.class)
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("无此品类");
                });
    }

    /** 按规格看螺纹钢。 */
    private static Shapes bySpec() {
        return Shapes.query().rows("SPEC").filter("PRODUCT", "700101");
    }

    // ================= US-S07 在引擎层强制可见品类范围 =================

    @Test
    void usS07Criterion2ScopeComesFromTheQualificationRegisterNotFromTheRequest() {
        // 请求的结构里没有企业、没有范围；同一个请求，不同的登录主体各得各的范围
        assertThat(Arrays.stream(QueryShapeRequest.class.getRecordComponents()).map(c -> c.getName()))
                .containsExactly("exit", "rows", "cols", "filters", "from", "to", "timeGrain");
        Shapes same = Shapes.query().rows("CATEGORY");
        assertThat(admit(MILL, same).visibleCategories()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        assertThat(admit(PIPE_MILL, same).visibleCategories()).containsExactly("PIPE");
        assertThat(scopes.asked).containsExactly(MILL, PIPE_MILL);
        // 想靠筛选条件带一个企业进来：拒绝
        assertRejected(Shapes.query().rows("CATEGORY").filter("ENTERPRISE_ID", "9705021"),
                QueryRejectReason.ENTERPRISE_DIMENSION);
    }

    @Test
    void usS07Criterion4CategoryWithPoolBelowNMinReturnsNoDataOnThatDateOthersUnaffected() {
        LocalDate from = LocalDate.of(2026, 11, 1);
        pools.fixed.put("HOT_ROLLED_COIL", List.of(
                new CategoryPoolSource.PoolCount(new DateSpan(from, LocalDate.of(2026, 11, 10)), 19),
                new CategoryPoolSource.PoolCount(new DateSpan(LocalDate.of(2026, 11, 11), LocalDate.of(2026, 11, 30)),
                        20)));
        AdmittedQuery query = admit(MILL, Shapes.query().rows("CATEGORY"));

        assertThat(pools.asked).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        // 19 家的那几天不返回，20 家的照常；建筑钢材不受影响。跨大类合计只含哪些大类，执行器照这份清单算
        assertThat(query.availability("HOT_ROLLED_COIL").availableOn(LocalDate.of(2026, 11, 10))).isFalse();
        assertThat(query.availability("HOT_ROLLED_COIL").availableOn(LocalDate.of(2026, 11, 11))).isTrue();
        assertThat(query.availability("HOT_ROLLED_COIL").availableSpans())
                .containsExactly(new DateSpan(LocalDate.of(2026, 11, 11), LocalDate.of(2026, 11, 30)));
        assertThat(query.availability("CONSTRUCTION_STEEL").availableThroughout()).isTrue();
    }

    @Test
    void usS07Criterion4NoPoolSourceMeansNoDataNotEverything() {
        QueryAdmission noSource = new QueryAdmission(scopes, CategoryPoolSource.UNAVAILABLE, sink,
                new FakeDirectory(), granularity, new FakeParams(), AdmissionFixtures.clock());
        AdmittedQuery query = noSource.admit(MILL, Shapes.query().rows("CATEGORY").request());
        assertThat(query.categories()).allSatisfy(
                code -> assertThat(query.availability(code).unavailableThroughout()).isTrue());
    }

    @Test
    void usS07Criterion7OutOfScopeCategoryReturnsNoSuchCategoryAndIsRecorded() {
        assertNoSuchCategory(MILL, Shapes.query().exit(QueryExit.PULL_API).rows("CATEGORY").filter("CATEGORY",
                "PIPE"));
        assertThat(sink.records).containsExactly("9705001|U:9705101|PULL_API|PIPE");
    }

    // ================= US-U23 清楚自己能看哪些品类 =================

    @Test
    void usU23Criterion2OutOfScopeCategoriesNeverAppearNotEvenAsPlaceholders() {
        AdmittedQuery query = admit(MILL, Shapes.query().rows("CATEGORY"));
        assertThat(query.visibleCategories()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        assertThat(query.categories()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        assertThat(query.granularities().keySet()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        assertThat(query.availability().keySet()).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        // 范围以外的大类连有效池都不去问
        assertThat(pools.asked).doesNotContain("PIPE", "SPECIAL_STEEL", "STAINLESS_STEEL", "AUX_MATERIAL");
    }

    @Test
    void usU23Criterion3OutOfScopeLooksExactlyLikeNonexistent() {
        List<Supplier<Shapes>> requests = List.of(
                () -> Shapes.query().rows("CATEGORY").filter("CATEGORY", "PIPE"),
                () -> Shapes.query().rows("CATEGORY").filter("CATEGORY", "NO_SUCH_CATEGORY"),
                () -> Shapes.query().rows("PRODUCT").filter("PRODUCT", "700501"),
                () -> Shapes.query().rows("PRODUCT").filter("PRODUCT", "799999"),
                () -> Shapes.query().rows("CATEGORY").filter("CATEGORY", "CONSTRUCTION_STEEL", "PIPE"));
        for (Supplier<Shapes> request : requests) {
            assertNoSuchCategory(MILL, request.get());
        }
        // 同一个大类，有资格的厂家拿得到
        assertThat(admit(PIPE_MILL, Shapes.query().rows("CATEGORY").filter("CATEGORY", "PIPE")).categories())
                .containsExactly("PIPE");
    }

    // ================= US-S16 品名以下的查询只接受整周期 =================

    @Test
    void usS16Criterion1SubProductQueryMustStartAndEndOnWholePeriods() {
        // 旬、月、季、年的首日到末日：接受
        for (String[] range : new String[][] {{"2026-11-11", "2026-11-20"}, {"2026-11-01", "2026-11-30"},
            {"2026-07-01", "2026-09-30"}, {"2025-01-01", "2025-12-31"}}) {
            assertThat(admit(MILL, bySpec().range(range[0], range[1])).judgementPeriods()).isNotEmpty();
        }
        // 起点或终点不在整周期的边上：拒绝。材质一级算在内；设了条件没有展开也算
        assertRejected(bySpec().range("2026-11-02", "2026-11-30"), QueryRejectReason.WHOLE_PERIOD_REQUIRED);
        assertRejected(bySpec().range("2026-11-01", "2026-11-29"), QueryRejectReason.WHOLE_PERIOD_REQUIRED);
        assertRejected(Shapes.query().rows("MATERIAL").filter("PRODUCT", "700101").range("2026-11-02", "2026-11-30"),
                QueryRejectReason.WHOLE_PERIOD_REQUIRED);
        assertRejected(Shapes.query().rows("TIME").grain("MONTH").filter("PRODUCT", "700101").filter("SPEC", "20")
                .range("2026-10-05", "2026-11-30"), QueryRejectReason.WHOLE_PERIOD_REQUIRED);
        // 不含周：整整一周（周一到周日）也不行
        assertRejected(bySpec().range("2026-11-02", "2026-11-08"), QueryRejectReason.WHOLE_PERIOD_REQUIRED);
        assertRejected(bySpec().rows("TIME").grain("WEEK").range("2026-11-01", "2026-11-30"),
                QueryRejectReason.WHOLE_PERIOD_TIME_GRAIN);
    }

    @Test
    void usS16Criterion2WhichPeriodIsReadFromTheCategoryConfiguration() {
        // 配置成旬：一个旬可以
        assertThat(admit(MILL, bySpec().range("2026-11-11", "2026-11-20")).judgementPeriods())
                .containsExactly(new DateSpan(LocalDate.of(2026, 11, 11), LocalDate.of(2026, 11, 20)));
        // 这个大类改成月：一个旬不再可以，整月可以；别的大类不跟着变
        granularity.wholePeriod("CONSTRUCTION_STEEL", DisclosureWholePeriod.MONTH, 2);
        assertRejected(bySpec().range("2026-11-11", "2026-11-20"), QueryRejectReason.WHOLE_PERIOD_REQUIRED);
        assertThat(admit(MILL, bySpec().range("2026-11-01", "2026-11-30")).judgementPeriods())
                .containsExactly(new DateSpan(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)));
        assertThat(admit(MILL, Shapes.query().rows("THICKNESS").filter("PRODUCT", "700201")
                .range("2026-11-11", "2026-11-20")).judgementPeriods()).hasSize(1);
    }

    @Test
    void usS16Criterion3UnfinishedCurrentPeriodIsNotAccepted() {
        // 今天 12 月 3 日：12 月上旬、12 月、第四季度、2026 年都没结束
        assertRejected(bySpec().range("2026-12-01", "2026-12-10"), QueryRejectReason.PERIOD_NOT_FINISHED);
        assertRejected(bySpec().range("2026-12-01", "2026-12-31"), QueryRejectReason.PERIOD_NOT_FINISHED);
        assertRejected(bySpec().range("2026-10-01", "2026-12-31"), QueryRejectReason.PERIOD_NOT_FINISHED);
        assertRejected(bySpec().range("2026-01-01", "2026-12-31"), QueryRejectReason.PERIOD_NOT_FINISHED);
        // 最晚到上一个已经结束的整周期
        assertThat(admit(MILL, bySpec().range("2026-11-21", "2026-11-30")).judgementPeriods()).hasSize(1);
    }

    @Test
    void usS16Criterion4RangeAcrossSeveralPeriodsIsSplitPeriodByPeriod() {
        assertThat(admit(MILL, bySpec().range("2026-10-21", "2026-11-20")).judgementPeriods()).containsExactly(
                new DateSpan(LocalDate.of(2026, 10, 21), LocalDate.of(2026, 10, 31)),
                new DateSpan(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 10)),
                new DateSpan(LocalDate.of(2026, 11, 11), LocalDate.of(2026, 11, 20)));
    }

    @Test
    void usS16Criterion5EveryExitIsCheckedByTheSameRuleAndRefusedAsInvalidParameter() {
        for (QueryExit exit : QueryExit.values()) {
            assertThatThrownBy(() -> admit(MILL, bySpec().exit(exit).range("2026-11-03", "2026-11-30")))
                    .as("出口 %s", exit).isInstanceOfSatisfying(QueryRejectedException.class, e -> {
                        assertThat(e.reason()).isEqualTo(QueryRejectReason.WHOLE_PERIOD_REQUIRED);
                        assertThat(e.errorCode().code()).isEqualTo(2003);
                        assertThat(e.errorCode().httpStatus()).isEqualTo(400);
                    });
            assertThatThrownBy(() -> admit(MILL, bySpec().exit(exit).range("2026-12-01", "2026-12-10")))
                    .as("出口 %s", exit).isInstanceOfSatisfying(QueryRejectedException.class,
                            e -> assertThat(e.reason()).isEqualTo(QueryRejectReason.PERIOD_NOT_FINISHED));
            assertThat(admit(MILL, bySpec().exit(exit).range("2026-11-01", "2026-11-30")).judgementPeriods())
                    .as("出口 %s", exit).hasSize(3);
        }
    }

    @Test
    void usS16Criterion6ProductLevelAndAboveAreNotRestricted() {
        // 任意起止、含今天、按周、按日都可以
        assertThat(admit(MILL, Shapes.query().rows("PRODUCT").range("2026-11-03", "2026-12-03")).judgementPeriods())
                .isEmpty();
        assertThat(admit(MILL, Shapes.query().rows("CATEGORY", "TIME").grain("WEEK")
                .range("2026-11-03", "2026-12-03")).categories()).hasSize(2);
        assertThat(admit(MILL, Shapes.query().rows("TIME").grain("DAY").filter("PRODUCT", "700101")
                .range("2026-11-29", "2026-12-02")).singleProduct()).contains(700101L);
    }
}
