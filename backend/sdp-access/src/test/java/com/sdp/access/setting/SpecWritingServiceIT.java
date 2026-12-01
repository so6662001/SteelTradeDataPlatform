package com.sdp.access.setting;

import static com.sdp.access.AccessTestKit.admin;
import static com.sdp.access.AccessTestKit.as;
import static com.sdp.access.AccessTestKit.assertError;
import static com.sdp.access.AccessTestKit.call;
import static com.sdp.access.AccessTestKit.downstream;
import static com.sdp.access.AccessTestKit.operator;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTestKit.CapturingAudit;
import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.AccessTime;
import com.sdp.access.setting.SpecWritingService.Current;
import com.sdp.access.setting.SpecWritingService.Overview;
import com.sdp.access.setting.persistence.biz.JdbcSpecWritingStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.Role;
import com.sdp.common.auth.RolePermissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 规格写法声明的全部规则在真的 TiDB 上（DN-131、PV-131，PRD V1.3 的 US-D36）：默认自动识别、改声明保存即生效、
 * 两个品名一起设、相同的不存、只有焊管和镀锌管、正式和沙箱各设各的、换一家企业互不相干、权限、并发、留痕、变更记录，
 * 以及给规格归一用的只读入口（按平台收到数据的时间取那一刻生效的声明）。
 * 表是照迁移脚本建的临时表（it_ups_spec_ 开头），读写用业务后台服务的真实账号；审计是内存里的替身。
 * 企业标识在这条线专用的 9640000 到 9644999 里。
 */
@SdpIntegrationTest
class SpecWritingServiceIT {

    /** 东八区 2026-12-01 10:00:00.000。 */
    private static final Instant START = Instant.parse("2026-12-01T02:00:00Z");
    private static final LocalDateTime START_LOCAL = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final long E1 = 9_640_701L;
    private static final long E2 = 9_640_702L;
    private static final long WELDED = SpecWritingProduct.WELDED_PIPE.productId();
    private static final long GALVANIZED = SpecWritingProduct.GALVANIZED_PIPE.productId();
    /** 主数据里方矩管的品名标识：按公称口径归一的品名里没有它。 */
    private static final long SQUARE_TUBE = 700_504L;

    private static UploadSettingItDb db;

    private final TestClock clock = new TestClock(START);
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final CapturingAudit captured = new CapturingAudit(audit);
    private final AtomicReference<Runnable> beforeTx = new AtomicReference<>();

    private JdbcSpecWritingStore store;
    private SpecWritingService service;
    private SpecWritingReader reader;

    @BeforeAll
    static void createTables() {
        db = UploadSettingItDb.create("it_ups_spec_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        store = db.specWritingStore();
        // 事务开始以前可以插进一段别的操作，用来摆出“读到以后、保存之前被别人改了”的局面
        TransactionOperations tx = new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                Runnable hook = beforeTx.getAndSet(null);
                if (hook != null) {
                    hook.run();
                }
                return db.appTransaction().execute(action);
            }
        };
        service = new SpecWritingService(store, tx, captured, new TestIds(), clock);
        reader = new SpecWritingReader(store);
    }

    // ------------------------------------------------------------------ 小工具

    private Overview change(long enterpriseId, AccessEnv env, SpecWriting writing, Long... productIds) {
        return call(admin(enterpriseId), () -> service.change(env, Arrays.asList(productIds), writing));
    }

    private Overview overview(long enterpriseId, AccessEnv env) {
        return call(admin(enterpriseId), () -> service.overview(env));
    }

    private static Current of(Overview overview, SpecWritingProduct product) {
        return overview.items().stream().filter(each -> each.product() == product).findFirst().orElseThrow();
    }

    private long rows() {
        Long count = db.admin().queryForObject("SELECT COUNT(declaration_id) FROM " + db.specWritingTable(),
                Long.class);
        return count == null ? 0 : count;
    }

    /** 表里这家企业这个环境这个品名的全部行，按序号。 */
    private List<Map<String, Object>> stored(long enterpriseId, AccessEnv env, long productId) {
        return db.admin().queryForList("SELECT declaration_id, change_seq, from_writing, to_writing, "
                + "DATE_FORMAT(effective_at, '%Y-%m-%d %H:%i:%s.%f') AS effective_at, changed_by, changed_by_name, "
                + "DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s.%f') AS created_at FROM " + db.specWritingTable()
                + " WHERE enterprise_id = ? AND env = ? AND product_id = ? ORDER BY change_seq", enterpriseId,
                env.name(), productId);
    }

    private static Instant instant(LocalDateTime local) {
        return local.atZone(AccessTime.ZONE).toInstant();
    }

    // ------------------------------------------------------------------ 看现在的声明

    @Test
    void 没有声明过_焊管镀锌管都是自动识别_没有生效时间_焊管在前() {
        Overview fresh = overview(E1, AccessEnv.PROD);
        assertThat(fresh.env()).isEqualTo(AccessEnv.PROD);
        assertThat(fresh.items()).extracting(Current::product)
                .containsExactly(SpecWritingProduct.WELDED_PIPE, SpecWritingProduct.GALVANIZED_PIPE);
        assertThat(fresh.items()).extracting(Current::writing).containsOnly(SpecWriting.AUTO);
        assertThat(fresh.items()).extracting(Current::effectiveAt).containsOnlyNulls();
        assertThat(SpecWriting.DEFAULT).isEqualTo(SpecWriting.AUTO);
        assertThat(rows()).as("看一眼不写任何行").isZero();
        assertThat(audit.rows()).as("查看不留痕").isEmpty();
    }

    @Test
    void 取值正好三种_品名正好焊管和镀锌管() {
        assertThat(SpecWriting.values()).extracting(Enum::name).containsExactly("AUTO", "NOMINAL", "OUTER_DIAMETER");
        assertThat(SpecWriting.values()).extracting(SpecWriting::label).containsExactly("自动识别", "公称口径", "外径");
        assertThat(SpecWritingProduct.values()).extracting(SpecWritingProduct::productName)
                .containsExactly("焊管", "镀锌管");
        assertThat(SpecWritingProduct.of(WELDED)).contains(SpecWritingProduct.WELDED_PIPE);
        assertThat(SpecWritingProduct.of(GALVANIZED)).contains(SpecWritingProduct.GALVANIZED_PIPE);
        assertThat(SpecWritingProduct.of(SQUARE_TUBE)).isEmpty();
        assertThat(SpecWritingProduct.of(0)).isEmpty();
    }

    // ------------------------------------------------------------------ 改声明

    @Test
    void 改声明_保存即生效_留一行记录_生效时间就是保存的时间_留痕() {
        Overview after = change(E1, AccessEnv.PROD, SpecWriting.OUTER_DIAMETER, WELDED);

        Current welded = of(after, SpecWritingProduct.WELDED_PIPE);
        assertThat(welded.writing()).isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(welded.effectiveAt()).isEqualTo(START_LOCAL);
        Current galvanized = of(after, SpecWritingProduct.GALVANIZED_PIPE);
        assertThat(galvanized.writing()).as("没选的品名不动").isEqualTo(SpecWriting.AUTO);
        assertThat(galvanized.effectiveAt()).isNull();
        assertThat(overview(E1, AccessEnv.PROD)).as("再看一遍和改完返回的一样").isEqualTo(after);

        List<Map<String, Object>> stored = stored(E1, AccessEnv.PROD, WELDED);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0)).containsEntry("change_seq", 1).containsEntry("from_writing", "AUTO")
                .containsEntry("to_writing", "OUTER_DIAMETER")
                .containsEntry("effective_at", "2026-12-01 10:00:00.000000")
                .containsEntry("created_at", "2026-12-01 10:00:00.000000")
                .containsEntry("changed_by", admin(E1).userId()).containsEntry("changed_by_name", "下游成员");
        assertThat(rows()).isEqualTo(1);

        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_SETTING_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).actor().type()).isEqualTo(AuditActorType.USER);
        assertThat(rows.get(0).actor().userId()).isEqualTo(admin(E1).userId());
        assertThat(rows.get(0).event().objectType()).isEqualTo("SPEC_WRITING_DECLARATION");
        assertThat(rows.get(0).event().objectId()).isEqualTo(String.valueOf(stored.get(0).get("declaration_id")));
        assertThat(rows.get(0).event().summary()).isEqualTo("修改规格写法声明");
        assertThat(captured.last().before()).containsOnlyKeys("环境", "焊管").containsEntry("环境", "PROD")
                .containsEntry("焊管", "自动识别");
        assertThat(captured.last().after()).containsOnlyKeys("环境", "焊管", "焊管的生效时间")
                .containsEntry("环境", "PROD").containsEntry("焊管", "外径")
                .containsEntry("焊管的生效时间", "2026-12-01 10:00:00");
        assertThat(audit.rows()).as("只有这一个动作的留痕").hasSize(2);
    }

    @Test
    void 改了又改_每次多一行_旧的行不动_原声明接着上一次的() {
        change(E1, AccessEnv.PROD, SpecWriting.OUTER_DIAMETER, WELDED);
        List<Map<String, Object>> first = stored(E1, AccessEnv.PROD, WELDED);
        clock.advance(Duration.ofMinutes(5));
        change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED);
        clock.advance(Duration.ofMinutes(5));
        Overview last = change(E1, AccessEnv.PROD, SpecWriting.AUTO, WELDED);

        List<Map<String, Object>> stored = stored(E1, AccessEnv.PROD, WELDED);
        assertThat(stored).extracting(row -> row.get("change_seq")).containsExactly(1, 2, 3);
        assertThat(stored).extracting(row -> row.get("from_writing"))
                .containsExactly("AUTO", "OUTER_DIAMETER", "NOMINAL");
        assertThat(stored).extracting(row -> row.get("to_writing"))
                .containsExactly("OUTER_DIAMETER", "NOMINAL", "AUTO");
        assertThat(stored).extracting(row -> row.get("effective_at")).containsExactly(
                "2026-12-01 10:00:00.000000", "2026-12-01 10:05:00.000000", "2026-12-01 10:10:00.000000");
        assertThat(stored.get(0)).as("第一次的那一行一个字没动").isEqualTo(first.get(0));
        Current welded = of(last, SpecWritingProduct.WELDED_PIPE);
        assertThat(welded.writing()).as("改回自动识别也是一次变更").isEqualTo(SpecWriting.AUTO);
        assertThat(welded.effectiveAt()).as("改回自动识别以后有生效时间").isEqualTo(START_LOCAL.plusMinutes(10));
    }

    @Test
    void 两个品名一起设_各留一行_同一个生效时间_只留一条痕_记录里焊管在前() {
        Overview after = change(E1, AccessEnv.SANDBOX, SpecWriting.NOMINAL, GALVANIZED, WELDED);

        assertThat(after.items()).extracting(Current::writing).containsExactly(SpecWriting.NOMINAL, SpecWriting.NOMINAL);
        assertThat(after.items()).extracting(Current::effectiveAt).containsExactly(START_LOCAL, START_LOCAL);
        assertThat(rows()).isEqualTo(2);
        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .as("一次保存一条留痕").containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(captured.last().before()).containsEntry("焊管", "自动识别").containsEntry("镀锌管", "自动识别");
        assertThat(captured.last().after()).containsEntry("环境", "SANDBOX").containsEntry("焊管", "公称口径")
                .containsEntry("镀锌管", "公称口径").containsEntry("焊管的生效时间", "2026-12-01 10:00:00")
                .containsEntry("镀锌管的生效时间", "2026-12-01 10:00:00");

        KeysetPage<SpecWritingDeclaration> log = call(admin(E1), () -> service.page(null, null, 20));
        assertThat(log.items()).extracting(SpecWritingDeclaration::productId).containsExactly(WELDED, GALVANIZED);
        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE).get(0).event().objectId())
                .as("留痕的对象是这次保存里的第一条（焊管的）").isEqualTo(String.valueOf(log.items().get(0).declarationId()));
    }

    @Test
    void 选的品名里已经是这一种的跳过_只改要改的() {
        change(E1, AccessEnv.PROD, SpecWriting.OUTER_DIAMETER, WELDED);
        audit.clear();
        clock.advance(Duration.ofHours(1));

        Overview after = change(E1, AccessEnv.PROD, SpecWriting.OUTER_DIAMETER, WELDED, GALVANIZED);

        assertThat(stored(E1, AccessEnv.PROD, WELDED)).as("焊管已经是外径，不多留一行").hasSize(1);
        assertThat(stored(E1, AccessEnv.PROD, GALVANIZED)).hasSize(1);
        assertThat(of(after, SpecWritingProduct.WELDED_PIPE).effectiveAt()).as("焊管的生效时间还是原来的")
                .isEqualTo(START_LOCAL);
        assertThat(of(after, SpecWritingProduct.GALVANIZED_PIPE).effectiveAt()).isEqualTo(START_LOCAL.plusHours(1));
        assertThat(captured.last().after()).as("留痕里只有改了的品名").containsOnlyKeys("环境", "镀锌管", "镀锌管的生效时间");
    }

    @Test
    void 和当前声明相同_不保存_不留行不留痕() {
        as(admin(E1), () -> {
            assertError(() -> service.change(AccessEnv.PROD, List.of(WELDED), SpecWriting.AUTO),
                    UploadSettingErrorCode.SPEC_WRITING_SAME_AS_CURRENT);
            assertError(() -> service.change(AccessEnv.PROD, List.of(WELDED, GALVANIZED), SpecWriting.AUTO),
                    UploadSettingErrorCode.SPEC_WRITING_SAME_AS_CURRENT);
        });
        change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED, GALVANIZED);
        audit.clear();
        as(admin(E1), () -> assertError(
                () -> service.change(AccessEnv.PROD, List.of(GALVANIZED, WELDED), SpecWriting.NOMINAL),
                UploadSettingErrorCode.SPEC_WRITING_SAME_AS_CURRENT));
        assertThat(rows()).isEqualTo(2);
        assertThat(audit.rows()).as("没有变更就不留痕").isEmpty();
        assertThat(UploadSettingErrorCode.SPEC_WRITING_SAME_AS_CURRENT.message()).isEqualTo("与当前声明相同，无需保存");
    }

    @Test
    void 同一个品名写了两遍只算一次() {
        Overview after = change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED, WELDED);
        assertThat(of(after, SpecWritingProduct.WELDED_PIPE).writing()).isEqualTo(SpecWriting.NOMINAL);
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void 不是焊管镀锌管的品名不能声明_带上一个也整个拒绝_一行都不存() {
        as(admin(E1), () -> {
            assertError(() -> service.change(AccessEnv.PROD, List.of(SQUARE_TUBE), SpecWriting.NOMINAL),
                    UploadSettingErrorCode.SPEC_WRITING_PRODUCT_NOT_SUPPORTED);
            assertError(() -> service.change(AccessEnv.PROD, List.of(WELDED, SQUARE_TUBE), SpecWriting.NOMINAL),
                    UploadSettingErrorCode.SPEC_WRITING_PRODUCT_NOT_SUPPORTED);
            assertError(() -> service.change(AccessEnv.PROD, List.of(-1L), SpecWriting.NOMINAL),
                    UploadSettingErrorCode.SPEC_WRITING_PRODUCT_NOT_SUPPORTED);
        });
        assertThat(rows()).isZero();
        assertThat(audit.rows()).as("校验没过的不留痕").isEmpty();
    }

    @Test
    void 缺了环境_品名_声明的都拒绝() {
        as(admin(E1), () -> {
            assertError(() -> service.overview(null), UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.change(null, List.of(WELDED), SpecWriting.NOMINAL),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.change(AccessEnv.PROD, List.of(WELDED), null),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.change(AccessEnv.PROD, null, SpecWriting.NOMINAL),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.change(AccessEnv.PROD, List.of(), SpecWriting.NOMINAL),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.change(AccessEnv.PROD, Arrays.asList(WELDED, null), SpecWriting.NOMINAL),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        });
        assertThat(rows()).isZero();
    }

    // ------------------------------------------------------------------ 环境、企业各管各的

    @Test
    void 正式和沙箱各设各的_沙箱的声明不影响正式() {
        change(E1, AccessEnv.SANDBOX, SpecWriting.OUTER_DIAMETER, WELDED);

        assertThat(of(overview(E1, AccessEnv.SANDBOX), SpecWritingProduct.WELDED_PIPE).writing())
                .isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(overview(E1, AccessEnv.PROD).items()).extracting(Current::writing).containsOnly(SpecWriting.AUTO);
        assertThat(reader.writingAt(E1, AccessEnv.SANDBOX, WELDED, START.plusSeconds(1)))
                .isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, START.plusSeconds(1))).isEqualTo(SpecWriting.AUTO);

        clock.advance(Duration.ofMinutes(1));
        change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED);
        assertThat(stored(E1, AccessEnv.PROD, WELDED)).as("正式环境的序号从 1 起，原声明是自动识别")
                .extracting(row -> row.get("change_seq") + ":" + row.get("from_writing")).containsExactly("1:AUTO");
        assertThat(of(overview(E1, AccessEnv.SANDBOX), SpecWritingProduct.WELDED_PIPE).writing())
                .isEqualTo(SpecWriting.OUTER_DIAMETER);
    }

    @Test
    void 企业只取登录态里的_别家企业的声明看不到也改不到() {
        change(E1, AccessEnv.PROD, SpecWriting.OUTER_DIAMETER, WELDED, GALVANIZED);

        assertThat(overview(E2, AccessEnv.PROD).items()).extracting(Current::writing).containsOnly(SpecWriting.AUTO);
        assertThat(call(admin(E2), () -> service.page(null, null, 20)).items()).isEmpty();
        assertThat(reader.writingAt(E2, AccessEnv.PROD, WELDED, START.plusSeconds(1))).isEqualTo(SpecWriting.AUTO);

        clock.advance(Duration.ofMinutes(1));
        change(E2, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED);
        assertThat(overview(E1, AccessEnv.PROD).items()).extracting(Current::writing)
                .containsOnly(SpecWriting.OUTER_DIAMETER);
        assertThat(call(admin(E1), () -> service.page(null, null, 20)).items())
                .extracting(SpecWritingDeclaration::enterpriseId).containsOnly(E1).hasSize(2);
        assertThat(call(admin(E2), () -> service.page(null, null, 20)).items())
                .extracting(SpecWritingDeclaration::enterpriseId).containsExactly(E2);
    }

    // ------------------------------------------------------------------ 权限

    /**
     * 照权限矩阵里“规格写法声明”这一行（Feature.DN_SPEC_WRITING，PRD 01 第 3.4 节）。业务方 2026-12-01 确认
     * （需求文档 V0.15 的 DN-131 第（3）点）：企业管理员和数据管理员都能改，接口对接员只能看。
     * 只读成员暂按看不到，OQ-261。
     */
    @Test
    void 权限矩阵里规格写法声明这一行_企业管理员和数据管理员操作_接口对接员只读_只读成员不可见() {
        // 下面几个权限用例写死的期望和权限矩阵里的这一行对得上：矩阵改了，这里先红，提醒跟着改
        assertThat(RolePermissions.rolesOf(PortalSide.DOWNSTREAM)).containsExactlyInAnyOrder(Role.DN_ADMIN,
                Role.DN_DATA, Role.DN_INTEGRATOR, Role.DN_READONLY);
        for (Role operate : List.of(Role.DN_ADMIN, Role.DN_DATA)) {
            assertThat(canRead(operate) && canOperate(operate)).as(operate + "：操作").isTrue();
        }
        assertThat(canRead(Role.DN_INTEGRATOR)).as("接口对接员：能看").isTrue();
        assertThat(canOperate(Role.DN_INTEGRATOR)).as("接口对接员：不能改").isFalse();
        assertThat(canRead(Role.DN_READONLY) || canOperate(Role.DN_READONLY)).as("只读成员：不可见").isFalse();
    }

    @Test
    void 企业管理员_能看能改_有修改的入口() {
        as(downstream(E1, Role.DN_ADMIN), () -> {
            Overview changed = service.change(AccessEnv.PROD, List.of(WELDED), SpecWriting.NOMINAL);
            assertThat(changed.canChange()).isTrue();
            assertThat(of(service.overview(AccessEnv.PROD), SpecWritingProduct.WELDED_PIPE).writing())
                    .isEqualTo(SpecWriting.NOMINAL);
            assertThat(service.overview(AccessEnv.PROD).canChange()).isTrue();
            assertThat(service.page(AccessEnv.PROD, null, 20).items()).hasSize(1);
        });
    }

    @Test
    void 接口对接员_能看_没有修改的入口_不能改_被拒绝的不留行不留痕() {
        change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED);

        as(downstream(E1, Role.DN_INTEGRATOR), () -> {
            Overview seen = service.overview(AccessEnv.PROD);
            assertThat(of(seen, SpecWritingProduct.WELDED_PIPE).writing()).isEqualTo(SpecWriting.NOMINAL);
            assertThat(seen.canChange()).as("接口对接员没有修改的入口").isFalse();
            assertThat(service.page(AccessEnv.PROD, null, 20).items()).hasSize(1);
            assertError(() -> service.change(AccessEnv.PROD, List.of(GALVANIZED), SpecWriting.NOMINAL),
                    CommonErrorCode.FORBIDDEN);
            assertError(() -> service.change(AccessEnv.SANDBOX, List.of(WELDED, GALVANIZED),
                    SpecWriting.OUTER_DIAMETER), CommonErrorCode.FORBIDDEN);
        });

        assertThat(rows()).as("被拒绝的一行都没有存").isEqualTo(1);
        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE)).as("只有企业管理员那一次的留痕")
                .extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
    }

    /** 只读成员暂按看不到（从严），OQ-261：业务方确认“谁能改”时没有提到只读成员。 */
    @Test
    void 只读成员和别的端的人_没登录的_看不到也改不了() {
        change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED);

        CurrentUser upstream = new CurrentUser(9_640_791L, E1, PortalSide.UPSTREAM, Set.of(Role.UP_ADMIN.code()),
                "up-admin", "厂家管理员");
        for (CurrentUser nobody : List.of(downstream(E1, Role.DN_READONLY), operator(9_640_792L), upstream)) {
            as(nobody, () -> {
                assertError(() -> service.overview(AccessEnv.PROD), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.page(AccessEnv.PROD, null, 20), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.change(AccessEnv.PROD, List.of(GALVANIZED), SpecWriting.NOMINAL),
                        CommonErrorCode.FORBIDDEN);
            });
        }
        assertError(() -> service.overview(AccessEnv.PROD), CommonErrorCode.UNAUTHENTICATED);
        assertError(() -> service.change(AccessEnv.PROD, List.of(GALVANIZED), SpecWriting.NOMINAL),
                CommonErrorCode.UNAUTHENTICATED);
        assertThat(rows()).as("被拒绝的一行都没有存").isEqualTo(1);
        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE)).as("只有企业管理员那一次的留痕")
                .extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
    }

    /** 业务方 2026-12-01 确认：数据管理员也能改声明。接着企业管理员那一次往下改，行上和留痕里的操作人都是他。 */
    @Test
    void 数据管理员能改声明_留一行记录_留痕_操作人是数据管理员() {
        change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED);
        CurrentUser data = downstream(E1, Role.DN_DATA);
        assertThat(data.userId()).isNotEqualTo(admin(E1).userId());

        Overview after = call(data,
                () -> service.change(AccessEnv.PROD, List.of(WELDED, GALVANIZED), SpecWriting.OUTER_DIAMETER));

        assertThat(after.canChange()).as("数据管理员有修改的入口").isTrue();
        assertThat(after.items()).extracting(Current::writing)
                .containsExactly(SpecWriting.OUTER_DIAMETER, SpecWriting.OUTER_DIAMETER);
        assertThat(call(data, () -> service.overview(AccessEnv.PROD))).isEqualTo(after);
        assertThat(stored(E1, AccessEnv.PROD, WELDED)).extracting(
                row -> row.get("change_seq") + ":" + row.get("from_writing") + ">" + row.get("to_writing") + " by "
                        + row.get("changed_by"))
                .containsExactly("1:AUTO>NOMINAL by " + admin(E1).userId(),
                        "2:NOMINAL>OUTER_DIAMETER by " + data.userId());
        assertThat(stored(E1, AccessEnv.PROD, GALVANIZED)).extracting(
                row -> row.get("change_seq") + ":" + row.get("from_writing") + ">" + row.get("to_writing") + " by "
                        + row.get("changed_by"))
                .containsExactly("1:AUTO>OUTER_DIAMETER by " + data.userId());
        assertThat(rows()).isEqualTo(3);

        List<InMemoryAuditLogger.Row> trail = audit.of(AuditAction.UPLOAD_SETTING_CHANGE);
        assertThat(trail).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(AuditOutcome.STARTED,
                AuditOutcome.SUCCESS, AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(trail.get(3).actor().userId()).isEqualTo(data.userId());
        assertThat(trail.get(3).event().objectType()).isEqualTo("SPEC_WRITING_DECLARATION");
        assertThat(captured.last().before()).containsEntry("环境", "PROD").containsEntry("焊管", "公称口径")
                .containsEntry("镀锌管", "自动识别");
        assertThat(captured.last().after()).containsEntry("焊管", "外径").containsEntry("镀锌管", "外径");

        // 沙箱环境他也能改；看变更记录也行
        call(data, () -> service.change(AccessEnv.SANDBOX, List.of(GALVANIZED), SpecWriting.NOMINAL));
        assertThat(call(data, () -> service.page(null, null, 20)).items()).hasSize(4);
    }

    private static boolean canRead(Role role) {
        return RolePermissions.permits(List.of(role), Feature.DN_SPEC_WRITING, AccessLevel.READ, FeatureAction.ANY);
    }

    private static boolean canOperate(Role role) {
        return RolePermissions.permits(List.of(role), Feature.DN_SPEC_WRITING, AccessLevel.OPERATE,
                FeatureAction.ANY);
    }

    /**
     * 直接看编译出来的类：服务里引用到的权限点只有“规格写法声明”这一个，没有借用“上传粒度”那一行
     * （那一行数据管理员只能看）。
     */
    @Test
    void 服务里的权限检查只用规格写法声明这一行_不借用上传粒度那一行() {
        JavaClass compiled = new ClassFileImporter().importClass(SpecWritingService.class);
        Set<String> features = new TreeSet<>();
        compiled.getFieldAccessesFromSelf().stream()
                .filter(access -> access.getTargetOwner().isEquivalentTo(Feature.class))
                .forEach(access -> features.add(access.getTarget().getName()));
        assertThat(features).containsExactly(Feature.DN_SPEC_WRITING.name());
    }

    // ------------------------------------------------------------------ 并发、时间

    @Test
    void 读到以后保存之前别人改了同一个品名_报冲突_两个品名一起设的整个回滚() {
        // 事务开始以前，另一个人把镀锌管改成了外径（序号 1）
        beforeTx.set(() -> db.admin().update("INSERT INTO " + db.specWritingTable() + " (declaration_id, "
                + "enterprise_id, env, product_id, change_seq, from_writing, to_writing, effective_at, changed_by, "
                + "changed_by_name, created_at) VALUES (9640701900, ?, 'PROD', ?, 1, 'AUTO', 'OUTER_DIAMETER', "
                + "'2026-12-01 09:59:59.500', 7, '别人', '2026-12-01 09:59:59.500')", E1, GALVANIZED));

        as(admin(E1), () -> assertError(
                () -> service.change(AccessEnv.PROD, List.of(WELDED, GALVANIZED), SpecWriting.NOMINAL),
                UploadSettingErrorCode.SPEC_WRITING_CONFLICT));

        assertThat(rows()).as("只有别人那一行；自己的焊管那一行也回滚了").isEqualTo(1);
        assertThat(stored(E1, AccessEnv.PROD, WELDED)).isEmpty();
        assertThat(of(overview(E1, AccessEnv.PROD), SpecWritingProduct.GALVANIZED_PIPE).writing())
                .isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);

        // 刷新以后再改就成了，接在别人那一次后面
        change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED, GALVANIZED);
        assertThat(stored(E1, AccessEnv.PROD, GALVANIZED)).extracting(
                row -> row.get("change_seq") + ":" + row.get("from_writing") + ">" + row.get("to_writing"))
                .containsExactly("1:AUTO>OUTER_DIAMETER", "2:OUTER_DIAMETER>NOMINAL");
    }

    @Test
    void 十二个人同时改同一个品名_存下来的记录首尾相接_没存上的都是冲突或者相同() throws Exception {
        int threads = 12;
        SpecWriting[] targets = {SpecWriting.NOMINAL, SpecWriting.OUTER_DIAMETER};
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                SpecWriting target = targets[i % 2];
                Callable<Object> work = () -> {
                    ready.countDown();
                    go.await();
                    try {
                        return call(admin(E1), () -> service.change(AccessEnv.PROD, List.of(WELDED), target));
                    } catch (BizException e) {
                        return e.errorCode();
                    }
                };
                futures.add(pool.submit(work));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            int saved = 0;
            for (Future<Object> future : futures) {
                Object result = future.get(30, TimeUnit.SECONDS);
                if (result instanceof Overview) {
                    saved++;
                } else {
                    assertThat(result).isIn(UploadSettingErrorCode.SPEC_WRITING_CONFLICT,
                            UploadSettingErrorCode.SPEC_WRITING_SAME_AS_CURRENT);
                }
            }
            List<Map<String, Object>> stored = stored(E1, AccessEnv.PROD, WELDED);
            assertThat(saved).as("至少有一个存上了").isPositive();
            assertThat(stored).as("存上了几个就有几行").hasSize(saved);
            String previous = "AUTO";
            String previousAt = "";
            for (int i = 0; i < stored.size(); i++) {
                Map<String, Object> row = stored.get(i);
                assertThat(row.get("change_seq")).isEqualTo(i + 1);
                assertThat(row.get("from_writing")).as("第 %d 行的原声明接着上一行的新声明", i + 1).isEqualTo(previous);
                assertThat(row.get("to_writing")).isNotEqualTo(previous);
                assertThat((String) row.get("effective_at")).as("生效时间一行比一行晚").isGreaterThan(previousAt);
                previous = (String) row.get("to_writing");
                previousAt = (String) row.get("effective_at");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 生效时间一定晚于上一次的_同一毫秒里连着改_钟往回拨了也一样() {
        change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED);
        // 钟没有走：同一毫秒里又改了一次
        change(E1, AccessEnv.PROD, SpecWriting.OUTER_DIAMETER, WELDED);
        // 另一台机器的钟慢了两秒
        clock.set(START.minusSeconds(2));
        change(E1, AccessEnv.PROD, SpecWriting.AUTO, WELDED);

        assertThat(stored(E1, AccessEnv.PROD, WELDED)).extracting(row -> row.get("effective_at")).containsExactly(
                "2026-12-01 10:00:00.000000", "2026-12-01 10:00:00.001000", "2026-12-01 10:00:00.002000");
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, START)).isEqualTo(SpecWriting.NOMINAL);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, START.plusMillis(1)))
                .isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, START.plusMillis(2))).isEqualTo(SpecWriting.AUTO);
    }

    @Test
    void 生效时间只到毫秒() {
        clock.set(Instant.parse("2026-12-01T02:00:00.123456789Z"));
        Overview after = change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED);
        assertThat(of(after, SpecWritingProduct.WELDED_PIPE).effectiveAt())
                .isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 0, 0, 123_000_000));
        assertThat(stored(E1, AccessEnv.PROD, WELDED).get(0)).containsEntry("effective_at", "2026-12-01 10:00:00.123000");
    }

    // ------------------------------------------------------------------ 给规格归一的只读入口

    @Test
    void 只读入口_按平台收到数据的时间取那一刻生效的声明_声明只管之后收到的数据() {
        // 10:00 改成外径，11:00 改成公称口径，12:00 改回自动识别
        change(E1, AccessEnv.PROD, SpecWriting.OUTER_DIAMETER, WELDED);
        clock.set(instant(START_LOCAL.plusHours(1)));
        change(E1, AccessEnv.PROD, SpecWriting.NOMINAL, WELDED);
        clock.set(instant(START_LOCAL.plusHours(2)));
        change(E1, AccessEnv.PROD, SpecWriting.AUTO, WELDED);

        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, instant(START_LOCAL.minusDays(30))))
                .as("第一次声明以前收到的：自动识别").isEqualTo(SpecWriting.AUTO);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, START.minusMillis(1)))
                .as("生效前一毫秒收到的还按原来的").isEqualTo(SpecWriting.AUTO);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, START))
                .as("收到的时间正好等于生效时间：用新声明").isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, START.plusMillis(1)))
                .isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, instant(START_LOCAL.plusHours(1)).minusMillis(1)))
                .as("第二次生效前一毫秒：还是第一次的").isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, instant(START_LOCAL.plusHours(1))))
                .isEqualTo(SpecWriting.NOMINAL);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, instant(START_LOCAL.plusMinutes(90))))
                .as("后来又改了，不影响那一刻收到的数据该用哪条").isEqualTo(SpecWriting.NOMINAL);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, instant(START_LOCAL.plusHours(2))))
                .isEqualTo(SpecWriting.AUTO);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, instant(START_LOCAL.plusYears(1))))
                .isEqualTo(SpecWriting.AUTO);
        // 不到一毫秒的零头：收到的时间比生效时间早 1 纳秒也算早
        assertThat(reader.writingAt(E1, AccessEnv.PROD, WELDED, START.minusNanos(1))).isEqualTo(SpecWriting.AUTO);

        assertThat(reader.writingAt(E1, AccessEnv.PROD, GALVANIZED, instant(START_LOCAL.plusMinutes(30))))
                .as("镀锌管没有声明过").isEqualTo(SpecWriting.AUTO);
        assertThat(reader.writingsAt(E1, AccessEnv.PROD, instant(START_LOCAL.plusMinutes(30)))).containsExactly(
                Map.entry(SpecWritingProduct.WELDED_PIPE, SpecWriting.OUTER_DIAMETER),
                Map.entry(SpecWritingProduct.GALVANIZED_PIPE, SpecWriting.AUTO));
    }

    @Test
    void 只读入口_不看登录态_别的品名一律自动识别_缺了环境或时间拒绝_不写任何东西() {
        change(E1, AccessEnv.PROD, SpecWriting.OUTER_DIAMETER, WELDED, GALVANIZED);
        audit.clear();
        long before = rows();

        // 这里没有登录的人
        assertThat(reader.writingAt(E1, AccessEnv.PROD, GALVANIZED, START)).isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, SQUARE_TUBE, START)).as("方矩管不归这项声明管")
                .isEqualTo(SpecWriting.AUTO);
        assertThat(reader.writingAt(E1, AccessEnv.PROD, 0L, START)).isEqualTo(SpecWriting.AUTO);
        assertError(() -> reader.writingAt(E1, null, WELDED, START),
                UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        assertError(() -> reader.writingAt(E1, AccessEnv.PROD, WELDED, null),
                UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        assertError(() -> reader.writingsAt(E1, AccessEnv.PROD, null),
                UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        assertThat(rows()).isEqualTo(before);
        assertThat(audit.rows()).isEmpty();
    }

    // ------------------------------------------------------------------ 变更记录

    @Test
    void 变更记录_新的在前_键集翻页不重不漏_可以只看一个环境_游标不对报格式错误() {
        List<Long> prodIds = new ArrayList<>();
        SpecWriting[] cycle = {SpecWriting.NOMINAL, SpecWriting.OUTER_DIAMETER, SpecWriting.AUTO};
        for (int i = 0; i < 5; i++) {
            change(E1, AccessEnv.PROD, cycle[i % 3], i % 2 == 0 ? WELDED : GALVANIZED);
            clock.advance(Duration.ofMinutes(1));
        }
        change(E1, AccessEnv.SANDBOX, SpecWriting.OUTER_DIAMETER, WELDED);
        change(E2, AccessEnv.PROD, SpecWriting.OUTER_DIAMETER, WELDED);
        db.admin().queryForList("SELECT declaration_id FROM " + db.specWritingTable()
                + " WHERE enterprise_id = ? AND env = 'PROD' ORDER BY declaration_id DESC", Long.class, E1)
                .forEach(prodIds::add);
        assertThat(prodIds).hasSize(5);

        List<Long> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String current = cursor;
            KeysetPage<SpecWritingDeclaration> page = call(admin(E1), () -> service.page(AccessEnv.PROD, current, 2));
            page.items().forEach(each -> seen.add(each.declarationId()));
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);
        assertThat(pages).isEqualTo(3);
        assertThat(seen).as("只有本企业正式环境的五条，新的在前").containsExactlyElementsOf(prodIds);

        KeysetPage<SpecWritingDeclaration> both = call(admin(E1), () -> service.page(null, null, 20));
        assertThat(both.items()).as("不限环境：两个环境的都有，没有别家企业的").hasSize(6)
                .extracting(SpecWritingDeclaration::enterpriseId).containsOnly(E1);
        assertThat(both.items().get(0).env()).as("最后改的是沙箱的").isEqualTo(AccessEnv.SANDBOX);
        assertThat(both.nextCursor()).isNull();
        KeysetPage<SpecWritingDeclaration> sandbox = call(admin(E1), () -> service.page(AccessEnv.SANDBOX, null, 20));
        assertThat(sandbox.items()).hasSize(1);
        SpecWritingDeclaration one = sandbox.items().get(0);
        assertThat(one.fromWriting()).isEqualTo(SpecWriting.AUTO);
        assertThat(one.toWriting()).isEqualTo(SpecWriting.OUTER_DIAMETER);
        assertThat(one.changedByName()).isEqualTo("下游成员");
        assertThat(one.effectiveAt()).isEqualTo(START_LOCAL.plusMinutes(5));

        as(admin(E1), () -> {
            assertError(() -> service.page(AccessEnv.PROD, "不是游标", 20), CommonErrorCode.INVALID_FIELD_FORMAT);
            assertError(() -> service.page(AccessEnv.PROD, null, 0),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.page(AccessEnv.PROD, null, 101),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        });
    }

    @Test
    void 操作人没有登记姓名的不记姓名_太长的截到列宽() {
        CurrentUser nameless = new CurrentUser(9_640_793L, E1, PortalSide.DOWNSTREAM, Set.of(Role.DN_ADMIN.code()),
                "dn-nameless", "  ");
        as(nameless, () -> service.change(AccessEnv.PROD, List.of(WELDED), SpecWriting.NOMINAL));
        CurrentUser longName = new CurrentUser(9_640_794L, E1, PortalSide.DOWNSTREAM, Set.of(Role.DN_ADMIN.code()),
                "dn-long", "名".repeat(80));
        as(longName, () -> service.change(AccessEnv.PROD, List.of(GALVANIZED), SpecWriting.NOMINAL));

        assertThat(stored(E1, AccessEnv.PROD, WELDED).get(0).get("changed_by_name")).isNull();
        assertThat(stored(E1, AccessEnv.PROD, WELDED).get(0)).containsEntry("changed_by", 9_640_793L);
        assertThat(stored(E1, AccessEnv.PROD, GALVANIZED).get(0)).containsEntry("changed_by_name", "名".repeat(64));
    }

    // ------------------------------------------------------------------ 留痕写不进去

    @Test
    void 留痕写不进去_什么都不改() {
        audit.failWrites(true);
        as(admin(E1), () -> assertThat(catchThrowable(
                () -> service.change(AccessEnv.PROD, List.of(WELDED, GALVANIZED), SpecWriting.NOMINAL)))
                .isInstanceOf(BizException.class));
        audit.failWrites(false);
        assertThat(rows()).isZero();
        assertThat(overview(E1, AccessEnv.PROD).items()).extracting(Current::writing).containsOnly(SpecWriting.AUTO);
    }
}
