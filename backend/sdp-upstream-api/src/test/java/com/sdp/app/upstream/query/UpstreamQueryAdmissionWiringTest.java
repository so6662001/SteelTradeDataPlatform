package com.sdp.app.upstream.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.engine.admission.AdmittedQuery;
import com.sdp.engine.admission.CategoryPoolSource;
import com.sdp.engine.admission.LoggingOutOfScopeRequestSink;
import com.sdp.engine.admission.OutOfScopeRequestSink;
import com.sdp.engine.admission.QueryAdmission;
import com.sdp.engine.admission.QueryExit;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShapeRequest;
import com.sdp.engine.admission.QuerySubject;
import com.sdp.engine.admission.VisibleScopeSource;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;

/**
 * 查询准入（T-M4-06）在上游查询服务里怎么接的，连真的 TiDB、用这个应用自己的数据库账号，只读正式的表（种子数据），不写。
 * 启动方式和冒烟测试一样，共用一个已经起好的应用。
 *
 * <ul>
 *   <li>可见范围接的是厂家资格登记；品类有效池、范围外请求用引擎默认的</li>
 *   <li>披露粒度的读取入口在这个应用里现在没有（数据库账号没有 disclosure_granularity 的授权），所以准入组件本身也没有；
 *       哪天读取入口装上了，准入组件跟着就有——这里只断言两者同有同无</li>
 *   <li>用真的可见范围、真的品类树、真的平台参数走一遍准入：范围外和不存在一模一样。披露粒度这一样用固定的替身</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class UpstreamQueryAdmissionWiringTest {

    /** 种子：虚构甲钢铁，资格大类是建筑钢材、热轧板卷。 */
    private static final long MILL_A = 9200001L;
    /** 种子：虚构辛实业，资格大类是管材。 */
    private static final long MILL_PIPE = 9200021L;
    /** 7N 线的测试企业号段里的一个，库里没有这家企业。 */
    private static final long NOBODY = 9705001L;

    /** 种子里的品名：螺纹钢（建筑钢材）、焊管（管材）。 */
    private static final String REBAR = "700101";
    private static final String WELDED_PIPE = "700501";

    @Autowired
    private ApplicationContext context;

    @Test
    void 可见范围接的是厂家资格登记_另外两个端口是引擎默认的() {
        assertThat(context.getBeansOfType(VisibleScopeSource.class)).hasSize(1);
        assertThat(context.getBean(VisibleScopeSource.class)).isInstanceOf(QualificationVisibleScopeSource.class);
        assertThat(context.getBean(CategoryPoolSource.class)).isSameAs(CategoryPoolSource.UNAVAILABLE);
        assertThat(context.getBean(OutOfScopeRequestSink.class)).isInstanceOf(LoggingOutOfScopeRequestSink.class);
    }

    @Test
    void 准入组件和披露粒度的读取入口同有同无() {
        boolean reader = !context.getBeansOfType(DisclosureGranularityReader.class).isEmpty();
        boolean admission = !context.getBeansOfType(QueryAdmission.class).isEmpty();
        assertThat(admission).isEqualTo(reader);
    }

    @Test
    void 可见范围就是资格登记里现在有效的资格大类() {
        VisibleScopeSource scopes = context.getBean(VisibleScopeSource.class);
        QualificationScopeQueries qualifications = context.getBean(QualificationScopeQueries.class);

        assertThat(scopes.visibleCategoryCodes(new QuerySubject(MILL_A, "U:9100001")))
                .isEqualTo(qualifications.categoryCodesOfEnterprise(MILL_A))
                .contains("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL").doesNotContain("PIPE", "AUX_MATERIAL");
        assertThat(scopes.visibleCategoryCodes(new QuerySubject(MILL_PIPE, "U:9100021")))
                .isEqualTo(qualifications.categoryCodesOfEnterprise(MILL_PIPE))
                .contains("PIPE").doesNotContain("CONSTRUCTION_STEEL");
        assertThat(scopes.visibleCategoryCodes(new QuerySubject(NOBODY, "U:9705101"))).isEmpty();
    }

    @Test
    void 用真的范围_品类树_参数走准入_范围外和不存在一模一样() {
        List<String> outOfScope = new ArrayList<>();
        QueryAdmission admission = new QueryAdmission(context.getBean(VisibleScopeSource.class),
                context.getBean(CategoryPoolSource.class),
                (subject, exit, categoryCode) -> outOfScope.add(subject.enterpriseId() + "|" + exit + "|"
                        + categoryCode),
                context.getBean(CategoryDirectory.class), fixedGranularity(), context.getBean(ParamReader.class),
                Clock.system(QueryAdmission.ZONE));
        QuerySubject millA = new QuerySubject(MILL_A, "U:9100001");
        QuerySubject millPipe = new QuerySubject(MILL_PIPE, "U:9100021");

        // 范围取自资格登记：同一个请求，两家厂家各看各的
        AdmittedQuery a = admission.admit(millA, byCategory());
        assertThat(a.categories()).contains("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL").doesNotContain("PIPE");
        assertThat(a.visibleCategories()).containsExactlyElementsOf(a.categories());
        AdmittedQuery p = admission.admit(millPipe, byCategory());
        assertThat(p.categories()).contains("PIPE").doesNotContain("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");

        // 品类有效池现在没有来源：每个大类整个范围都不返回数据
        assertThat(a.categories()).allSatisfy(code -> {
            assertThat(a.availability(code).unavailableThroughout()).isTrue();
            assertThat(a.availability(code).availableSpans()).isEmpty();
        });

        // 参数取自参数中心此刻生效的值
        var snapshot = context.getBean(ParamReader.class).snapshot();
        assertThat(a.paramRevision()).isEqualTo(snapshot.revision());
        assertThat(a.rollupParams().minStandaloneMembers()).isEqualTo(snapshot.intValue(
                com.sdp.common.params.PlatformParams.DISCLOSURE_ROLLUP_MIN_STANDALONE));
        assertThat(a.disclosureParams().nMin()).isEqualTo(snapshot.intValue(
                com.sdp.common.params.PlatformParams.DISCLOSURE_N_MIN));

        // 甲钢铁点名管材（存在、范围外）和点名一个不存在的大类：同一个错误码、同一句提示
        assertNoSuchCategory(() -> admission.admit(millA, selecting("CATEGORY", "PIPE")));
        assertNoSuchCategory(() -> admission.admit(millA, selecting("CATEGORY", "T_M4_06_NO_SUCH")));
        assertNoSuchCategory(() -> admission.admit(millA, selecting("PRODUCT", WELDED_PIPE)));
        assertNoSuchCategory(() -> admission.admit(millA, selecting("PRODUCT", "9705999")));
        assertThat(outOfScope).containsExactly(MILL_A + "|MULTI_DIM_QUERY|PIPE", MILL_A + "|MULTI_DIM_QUERY|PIPE");
        // 管材厂家点名管材、焊管：可以
        assertThat(admission.admit(millPipe, selecting("CATEGORY", "PIPE")).categories()).containsExactly("PIPE");
        assertThat(admission.admit(millPipe, selecting("PRODUCT", WELDED_PIPE)).products()).containsExactly(700501L);
        // 反过来，管材厂家看不到螺纹钢
        assertNoSuchCategory(() -> admission.admit(millPipe, selecting("PRODUCT", REBAR)));

        // 库里没有的企业：什么都看不到
        assertThatThrownBy(() -> admission.admit(new QuerySubject(NOBODY, "U:9705101"), byCategory()))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));

        // 形态的规则照常：品名 × 省（暂定）、品名以下 × 省（需求 21.21）
        assertRejected(() -> admission.admit(millA, new QueryShapeRequest(QueryExit.EXPORT, List.of("PROVINCE"),
                List.of("PRODUCT"), List.of(), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null)),
                QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
        assertRejected(() -> admission.admit(millA, new QueryShapeRequest(QueryExit.PULL_API, List.of("SPEC"),
                List.of("PROVINCE"), List.of(QueryShapeRequest.Filter.include("PRODUCT", REBAR)),
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null)),
                QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
        // 大类 × 省、不分品类只按销售大区（暂定，OQ-412）：分地区的一律暂不提供
        assertRejected(() -> admission.admit(millA, new QueryShapeRequest(QueryExit.DASHBOARD, List.of("PROVINCE"),
                List.of("CATEGORY"), List.of(), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null)),
                QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
        assertRejected(() -> admission.admit(millPipe, new QueryShapeRequest(QueryExit.SCHEDULED_SEND,
                List.of("SALES_REGION"), List.of(), List.of(), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30),
                null)), QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
    }

    private static QueryShapeRequest byCategory() {
        return new QueryShapeRequest(QueryExit.MULTI_DIM_QUERY, List.of("CATEGORY"), List.of(), List.of(),
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null);
    }

    private static QueryShapeRequest selecting(String dim, String member) {
        return new QueryShapeRequest(QueryExit.MULTI_DIM_QUERY, List.of("CATEGORY"), List.of(),
                List.of(QueryShapeRequest.Filter.include(dim, member)), LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), null);
    }

    private static void assertNoSuchCategory(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isExactlyInstanceOf(BizException.class)
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo(QueryAdmission.NO_SUCH_CATEGORY);
                });
    }

    private static void assertRejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                       QueryRejectReason reason) {
        assertThatThrownBy(call).isInstanceOfSatisfying(QueryRejectedException.class, e -> {
            assertThat(e.reason()).isEqualTo(reason);
            assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
        });
    }

    /** 这个应用里没有披露粒度的读取入口，这里给一份固定的：到地级市、到日、到规格段，整周期取旬。 */
    private static DisclosureGranularityReader fixedGranularity() {
        DisclosureGranularity widest = new DisclosureGranularity(DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.SPEC_BAND, DisclosureSubProductRegion.PROVINCE, DisclosureWholePeriod.TEN_DAY);
        List<CategoryDisclosureGranularity> rows = new ArrayList<>();
        for (String code : List.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "PIPE")) {
            rows.add(new CategoryDisclosureGranularity(code, widest, 0, null, null));
        }
        DisclosureGranularitySnapshot snapshot = new DisclosureGranularitySnapshot(rows, DisclosureRegionGrain.CITY,
                DisclosureTimeGrain.DAY, DisclosureWholePeriod.TEN_DAY, LocalDateTime.now());
        return new DisclosureGranularityReader() {
            @Override
            public DisclosureGranularitySnapshot snapshot() {
                return snapshot;
            }

            @Override
            public DisclosureGranularitySnapshot fresh() {
                return snapshot;
            }
        };
    }
}
