package com.sdp.access;

import static com.sdp.access.AccessTestKit.admin;
import static com.sdp.access.AccessTestKit.as;
import static com.sdp.access.AccessTestKit.assertError;
import static com.sdp.access.AccessTestKit.call;
import static com.sdp.access.AccessTestKit.downstream;
import static com.sdp.access.AccessTestKit.operator;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessCallLogStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

/**
 * 调用日志在真的 TiDB 上：写入入口成批写、下游按环境查、只看近 30 天、按来源系统和成功失败筛选、键集翻页、换企业看不到。
 * 表是照迁移脚本建的临时表（it_acc_log_ 开头，按月分区）。写入方以后是网关（T-M2-02），这里用测试数据经写入入口写。
 */
@SdpIntegrationTest
class AccessCallLogIT {

    /** 东八区 2026-12-10 10:00。往回 30 天是 11 月 10 日，跨 11 月、12 月两个分区。 */
    private static final Instant NOW = Instant.parse("2026-12-10T02:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);
    private static final LocalDate FIRST_VISIBLE = LocalDate.of(2026, 11, 10);
    private static final long E1 = 9_615_201L;
    private static final long E2 = 9_615_202L;
    private static final long APP_NC = 9_615_201_001L;
    private static final long APP_K3 = 9_615_201_002L;
    private static final long APP_SANDBOX = 9_615_201_003L;
    private static final long APP_OTHER = 9_615_202_001L;

    private static AccessItDb db;
    private static final TestClock CLOCK = new TestClock(NOW);
    private static JdbcAccessAppStore apps;
    private static JdbcAccessCallLogStore logs;
    private static AccessCallLogWriter writer;
    private static AccessCallLogQueries queries;
    private static final List<AccessCallRecord> WRITTEN = new ArrayList<>();
    private static long nextCallId = 7_000_000_000_000L;

    @BeforeAll
    static void createTablesAndWrite() {
        db = AccessItDb.create("it_acc_log_");
        apps = new JdbcAccessAppStore(db.app(), db.tables());
        logs = new JdbcAccessCallLogStore(db.app(), db.appTransaction(), db.tables());
        writer = new AccessCallLogWriter(logs, CLOCK);
        queries = new AccessCallLogQueries(logs, apps, CLOCK);

        LocalDateTime created = AccessTime.now(CLOCK).minusDays(60);
        apps.insert(app(APP_NC, E1, AccessEnv.PROD, "hy96152010010001", "ERP-NC", created), 1L);
        apps.insert(app(APP_K3, E1, AccessEnv.PROD, "hy96152010020001", "ERP-K3", created), 1L);
        apps.insert(app(APP_SANDBOX, E1, AccessEnv.SANDBOX, "sbx9615201003001", "ERP-NC", created), 1L);
        apps.insert(app(APP_OTHER, E2, AccessEnv.PROD, "hy96152020010001", "ERP-NC", created), 1L);

        // 企业一的用友应用：从 32 天前到今天每天 4 次（其中 31、32 天前的已经出了保留期），每 10 次失败 1 次
        for (int daysAgo = 32; daysAgo >= 0; daysAgo--) {
            for (int i = 0; i < 4; i++) {
                add(E1, AccessEnv.PROD, APP_NC, "ERP-NC", TODAY.minusDays(daysAgo).atTime(8 + i, 12, 7));
            }
        }
        // 企业一的金蝶应用 40 次、沙箱应用 25 次；企业二 30 次
        for (int i = 0; i < 40; i++) {
            add(E1, AccessEnv.PROD, APP_K3, "ERP-K3", TODAY.minusDays(i % 20).atTime(14, i, 0));
        }
        for (int i = 0; i < 25; i++) {
            add(E1, AccessEnv.SANDBOX, APP_SANDBOX, "ERP-NC", TODAY.minusDays(i % 5).atTime(16, i, 0));
        }
        for (int i = 0; i < 30; i++) {
            add(E2, AccessEnv.PROD, APP_OTHER, "ERP-NC", TODAY.minusDays(i % 3).atTime(9, i, 0));
        }
        writer.write(WRITTEN);
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    private static AccessApp app(long appId, long enterpriseId, AccessEnv env, String appKey, String sourceSystem,
            LocalDateTime at) {
        return new AccessApp(appId, enterpriseId, env, appKey, "测试应用", sourceSystem, "测试系统",
                AccessAppStatus.ENABLED, false, List.of(), null, null, 1, at, at);
    }

    private static void add(long enterpriseId, AccessEnv env, long appId, String sourceSystem, LocalDateTime at) {
        long callId = nextCallId++;
        boolean failed = callId % 10 == 3;
        WRITTEN.add(new AccessCallRecord(callId, enterpriseId, env, appId, sourceSystem, at, "POST /sales/batch",
                failed ? null : "B" + callId, failed ? null : 120, failed ? 401 : 200, failed ? 1002 : 0,
                failed ? "签名错误" : "成功", failed ? List.of() : List.of("PRICE_DROPPED", "QTY_ROUNDED"), 86,
                "req-" + callId));
    }

    private static List<AccessCallRecord> expected(long enterpriseId, AccessEnv env) {
        return WRITTEN.stream()
                .filter(r -> r.enterpriseId() == enterpriseId && r.env() == env
                        && !r.calledAt().toLocalDate().isBefore(FIRST_VISIBLE))
                .sorted(Comparator.comparing((AccessCallRecord r) -> r.calledAt().toLocalDate())
                        .thenComparing(AccessCallRecord::callId).reversed())
                .toList();
    }

    private static List<AccessCallLog> readAll(CurrentUser user, AccessEnv env, String sourceSystem, Boolean success,
            int pageSize) {
        List<AccessCallLog> all = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String current = cursor;
            KeysetPage<AccessCallLog> page = call(user,
                    () -> queries.page(env, sourceSystem, success, current, pageSize));
            assertThat(page.items().size()).isLessThanOrEqualTo(pageSize);
            all.addAll(page.items());
            cursor = page.nextCursor();
            assertThat(++pages).as("翻不到头").isLessThan(200);
        } while (cursor != null);
        return all;
    }

    @Test
    void 写进去的每一行都读得回来_内容一样() {
        assertThat(db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().log(), Long.class))
                .isEqualTo(WRITTEN.size()).isEqualTo(33 * 4 + 40 + 25 + 30);
        List<AccessCallLog> all = readAll(admin(E1), AccessEnv.PROD, null, null, 100);
        AccessCallRecord okRecord = expected(E1, AccessEnv.PROD).stream().filter(AccessCallRecord::success).findFirst()
                .orElseThrow();
        AccessCallLog ok = all.stream().filter(log -> log.callId() == okRecord.callId()).findFirst().orElseThrow();
        assertThat(ok.enterpriseId()).isEqualTo(E1);
        assertThat(ok.env()).isEqualTo(AccessEnv.PROD);
        assertThat(ok.callDate()).isEqualTo(okRecord.calledAt().toLocalDate());
        assertThat(ok.calledAt()).isEqualTo(okRecord.calledAt());
        assertThat(ok.appId()).isEqualTo(okRecord.appId());
        assertThat(ok.sourceSystem()).isEqualTo(okRecord.sourceSystem());
        assertThat(ok.api()).isEqualTo("POST /sales/batch");
        assertThat(ok.batchNo()).isEqualTo("B" + ok.callId());
        assertThat(ok.rowCount()).isEqualTo(120);
        assertThat(ok.httpStatus()).isEqualTo(200);
        assertThat(ok.resultCode()).isZero();
        assertThat(ok.resultMessage()).isEqualTo("成功");
        assertThat(ok.success()).isTrue();
        assertThat(ok.hintCodes()).containsExactly("PRICE_DROPPED", "QTY_ROUNDED");
        assertThat(ok.durationMs()).isEqualTo(86);
        assertThat(ok.requestId()).isEqualTo("req-" + ok.callId());

        AccessCallLog failed = all.stream().filter(log -> !log.success()).findFirst().orElseThrow();
        assertThat(failed.batchNo()).isNull();
        assertThat(failed.rowCount()).isNull();
        assertThat(failed.httpStatus()).isEqualTo(401);
        assertThat(failed.resultCode()).isEqualTo(1002);
        assertThat(failed.resultMessage()).isEqualTo("签名错误");
        assertThat(failed.hintCodes()).isEmpty();
    }

    @Test
    void 下游只看得到近三十天的_新的在前_一页一页翻到头不重不漏() {
        List<AccessCallRecord> expected = expected(E1, AccessEnv.PROD);
        // 用友 31 天乘 4 次（31、32 天前的 8 次看不到），金蝶 40 次
        assertThat(expected).hasSize(31 * 4 + 40);
        for (int pageSize : new int[] {1, 20, 50, 100}) {
            if (pageSize == 1) {
                // 一条一页只翻前几页，看衔接
                String cursor = null;
                for (int i = 0; i < 5; i++) {
                    String current = cursor;
                    KeysetPage<AccessCallLog> page = call(admin(E1),
                            () -> queries.page(AccessEnv.PROD, null, null, current, 1));
                    assertThat(page.items()).extracting(AccessCallLog::callId)
                            .containsExactly(expected.get(i).callId());
                    cursor = page.nextCursor();
                }
                continue;
            }
            List<AccessCallLog> all = readAll(admin(E1), AccessEnv.PROD, null, null, pageSize);
            assertThat(all).extracting(AccessCallLog::callId).as("一页 " + pageSize + " 条")
                    .containsExactlyElementsOf(expected.stream().map(AccessCallRecord::callId).toList());
            assertThat(all).allSatisfy(log -> assertThat(log.callDate()).isBetween(FIRST_VISIBLE, TODAY));
        }
    }

    @Test
    void 按来源系统筛选_按成功失败筛选_两个一起筛选() {
        List<AccessCallRecord> prod = expected(E1, AccessEnv.PROD);

        assertThat(readAll(admin(E1), AccessEnv.PROD, "ERP-K3", null, 20)).extracting(AccessCallLog::callId)
                .containsExactlyElementsOf(prod.stream().filter(r -> r.appId() == APP_K3)
                        .map(AccessCallRecord::callId).toList())
                .hasSize(40);
        assertThat(readAll(admin(E1), AccessEnv.PROD, " ERP-NC ", null, 50)).extracting(AccessCallLog::callId)
                .containsExactlyElementsOf(prod.stream().filter(r -> r.appId() == APP_NC)
                        .map(AccessCallRecord::callId).toList());

        List<Long> failedIds = prod.stream().filter(r -> !r.success()).map(AccessCallRecord::callId).toList();
        assertThat(failedIds).isNotEmpty();
        assertThat(readAll(admin(E1), AccessEnv.PROD, null, false, 5)).extracting(AccessCallLog::callId)
                .containsExactlyElementsOf(failedIds);
        assertThat(readAll(admin(E1), AccessEnv.PROD, null, true, 100)).extracting(AccessCallLog::callId)
                .containsExactlyElementsOf(prod.stream().filter(AccessCallRecord::success)
                        .map(AccessCallRecord::callId).toList());

        assertThat(readAll(admin(E1), AccessEnv.PROD, "ERP-NC", false, 3)).extracting(AccessCallLog::callId)
                .containsExactlyElementsOf(prod.stream().filter(r -> r.appId() == APP_NC && !r.success())
                        .map(AccessCallRecord::callId).toList());
        assertThat(readAll(admin(E1), AccessEnv.PROD, "ERP-K3", true, 7)).extracting(AccessCallLog::callId)
                .containsExactlyElementsOf(prod.stream().filter(r -> r.appId() == APP_K3 && r.success())
                        .map(AccessCallRecord::callId).toList());

        // 这家企业在这个环境里没有这个来源系统：空的，不报错
        assertThat(readAll(admin(E1), AccessEnv.PROD, "ERP-SAP", null, 20)).isEmpty();
        assertThat(readAll(admin(E1), AccessEnv.SANDBOX, "ERP-K3", null, 20)).isEmpty();
    }

    @Test
    void 沙箱和正式的日志分开看_换一家企业看不到别家的() {
        assertThat(readAll(admin(E1), AccessEnv.SANDBOX, null, null, 20))
                .hasSize(25).allSatisfy(log -> {
                    assertThat(log.env()).isEqualTo(AccessEnv.SANDBOX);
                    assertThat(log.appId()).isEqualTo(APP_SANDBOX);
                });
        assertThat(readAll(admin(E1), AccessEnv.PROD, null, null, 100))
                .allSatisfy(log -> assertThat(log.env()).isEqualTo(AccessEnv.PROD))
                .noneMatch(log -> log.appId() == APP_SANDBOX || log.appId() == APP_OTHER);

        assertThat(readAll(admin(E2), AccessEnv.PROD, null, null, 20))
                .hasSize(30).allSatisfy(log -> assertThat(log.enterpriseId()).isEqualTo(E2));
        assertThat(readAll(admin(E2), AccessEnv.SANDBOX, null, null, 20)).isEmpty();
        assertThat(readAll(admin(9_615_299L), AccessEnv.PROD, null, null, 20)).isEmpty();

        // 拿企业一翻页得到的游标去翻企业二的：还是只有企业二自己的
        String cursor = call(admin(E1), () -> queries.page(AccessEnv.PROD, null, null, null, 5)).nextCursor();
        assertThat(call(admin(E2), () -> queries.page(AccessEnv.PROD, null, null, cursor, 100)).items())
                .allSatisfy(log -> assertThat(log.enterpriseId()).isEqualTo(E2));
    }

    @Test
    void 权限_数据管理员和接口对接员能看_只读成员和平台的人不行_没登录不行() {
        assertThat(readAll(downstream(E1, Role.DN_DATA), AccessEnv.SANDBOX, null, null, 100)).hasSize(25);
        assertThat(readAll(downstream(E1, Role.DN_INTEGRATOR), AccessEnv.SANDBOX, null, null, 100)).hasSize(25);
        as(downstream(E1, Role.DN_READONLY), () -> assertError(
                () -> queries.page(AccessEnv.PROD, null, null, null, 20), CommonErrorCode.FORBIDDEN));
        as(operator(9_615_901L), () -> assertError(
                () -> queries.page(AccessEnv.PROD, null, null, null, 20), CommonErrorCode.FORBIDDEN));
        assertError(() -> queries.page(AccessEnv.PROD, null, null, null, 20), CommonErrorCode.UNAUTHENTICATED);
    }

    @Test
    void 参数不对的_报错不查库() {
        as(admin(E1), () -> {
            assertError(() -> queries.page(null, null, null, null, 20), AccessErrorCode.ACCESS_LOG_FILTER_INVALID);
            assertError(() -> queries.page(AccessEnv.PROD, null, null, null, 0),
                    AccessErrorCode.ACCESS_LOG_FILTER_INVALID);
            assertError(() -> queries.page(AccessEnv.PROD, null, null, null, 101),
                    AccessErrorCode.ACCESS_LOG_FILTER_INVALID);
            assertError(() -> queries.page(AccessEnv.PROD, null, null, "不是游标", 20),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
        });
    }

    @Test
    void 应用清单上的最近调用时间_取保留期内最近的一次_没有调用的为空() {
        AccessAppSupport support = new AccessAppSupport(apps,
                new JdbcAccessSecretStore(db.app(), db.tables()), logs, db.appTransaction(),
                new InMemoryAuditLogger(), List.of(), CLOCK);
        List<AccessAppView> views = support.views(apps.list(E1, AccessEnv.PROD), List.of());
        assertThat(views).extracting(view -> view.app().sourceSystem()).containsExactly("ERP-K3", "ERP-NC");
        assertThat(views.get(0).lastCalledAt()).isEqualTo(WRITTEN.stream().filter(r -> r.appId() == APP_K3)
                .max(Comparator.comparing((AccessCallRecord r) -> r.calledAt().toLocalDate())
                        .thenComparing(AccessCallRecord::callId)).orElseThrow().calledAt());
        assertThat(views.get(1).lastCalledAt()).isEqualTo(TODAY.atTime(11, 12, 7));

        long idle = 9_615_201_009L;
        apps.insert(app(idle, E1, AccessEnv.PROD, "hy96152010090001", "ERP-IDLE", AccessTime.now(CLOCK)), 1L);
        try {
            assertThat(support.view(apps.find(idle).orElseThrow()).lastCalledAt()).isNull();
        } finally {
            db.admin().update("DELETE FROM " + db.tables().app() + " WHERE app_id = ?", idle);
        }
    }

    @Test
    void 同一个调用标识重写一遍_主键冲突报错_不会写出两份() {
        AccessCallRecord again = WRITTEN.get(WRITTEN.size() - 1);
        assertThatThrownBy(() -> writer.write(List.of(again))).isInstanceOf(DuplicateKeyException.class);
        assertThat(db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().log() + " WHERE call_id = ?",
                Long.class, again.callId())).isEqualTo(1);
        writer.write(List.of());
    }

    @Test
    void 日志落在各自月份的分区里() {
        List<String> used = db.admin().queryForList("SELECT partition_name FROM information_schema.partitions "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND table_rows > 0 ORDER BY partition_name",
                String.class, db.tables().log());
        db.admin().execute("ANALYZE TABLE " + db.tables().log());
        Long november = db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().log()
                + " PARTITION (p202611)", Long.class);
        Long december = db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().log()
                + " PARTITION (p202612)", Long.class);
        long expectedNovember = WRITTEN.stream().filter(r -> r.calledAt().getMonthValue() == 11).count();
        assertThat(november).isEqualTo(expectedNovember).isPositive();
        assertThat(december).isEqualTo(WRITTEN.size() - expectedNovember).isPositive();
        assertThat(used).as("统计信息没刷新时可能是空的，有的话只会是这两个月").isSubsetOf("p202611", "p202612");
    }
}
