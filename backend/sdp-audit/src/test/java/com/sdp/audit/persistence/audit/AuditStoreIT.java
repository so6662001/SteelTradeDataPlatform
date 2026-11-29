package com.sdp.audit.persistence.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.audit.AuditDigest;
import com.sdp.audit.AuditRow;
import com.sdp.audit.AuditStore;
import com.sdp.audit.AuditStoreException;
import com.sdp.audit.BufferedQueryAuditRecorder;
import com.sdp.audit.ChainStamp;
import com.sdp.audit.ChainedAppender;
import com.sdp.audit.DefaultAuditLogger;
import com.sdp.audit.QueryAuditRow;
import com.sdp.audit.SdpAuditAutoConfiguration;
import com.sdp.audit.Stamped;
import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.audit.QueryAuditEntry;
import com.sdp.common.audit.QueryChannel;
import com.sdp.common.audit.QueryConditions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 审计行写进真的 TiDB 再读回来：字段一致、摘要对得上、动过手脚查得出来；
 * 写失败时业务不执行；在业务库的事务里，结果行按事务的真实结果写。
 * 用和正式表结构相同的临时表（it_audit_ 开头），不动正式的表；写入用业务后台服务的真实账号。
 */
@SdpIntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class AuditStoreIT {

    private static final String LOG_TABLE = "it_audit_store_log";
    private static final String QUERY_TABLE = "it_audit_store_query";
    private static final long ENTERPRISE = 9_400_001L;
    private static final String CONTENT = "把最少企业数从 5 调到 6（“季度复核”）😀";

    private static final AtomicLong NEXT_ID = new AtomicLong(System.currentTimeMillis() * 1000);
    private static final IdGenerator IDS = NEXT_ID::incrementAndGet;
    private static final Clock CLOCK = Clock.system(AuditItDb.ZONE);

    private static JdbcTemplate admin;
    private static JdbcTemplate app;

    /** 写进去的每一行，照原样记一份，用来和读回来的比。 */
    private final List<Stamped<AuditRow>> written = new ArrayList<>();
    private DefaultAuditLogger logger;

    @BeforeAll
    static void createTables() {
        admin = AuditItDb.admin();
        app = AuditItDb.as(SdpApp.BIZ_API);
        AuditItDb.createAuditLogLike(LOG_TABLE);
        AuditItDb.createQueryAuditLike(QUERY_TABLE);
    }

    @AfterAll
    static void dropTables() {
        AuditItDb.drop(LOG_TABLE);
        AuditItDb.drop(QUERY_TABLE);
    }

    @BeforeEach
    void setUp() {
        admin.execute("TRUNCATE TABLE " + LOG_TABLE);
        admin.execute("TRUNCATE TABLE " + QUERY_TABLE);
        RequestContext.setRequestId("req-0123456789abcdef");
        RequestContext.setCurrentUser(new CurrentUser(501L, ENTERPRISE, PortalSide.DOWNSTREAM, Set.of("ENT_ADMIN")));
        logger = loggerOn(LOG_TABLE);
    }

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    private DefaultAuditLogger loggerOn(String table) {
        JdbcAuditLogStore store = new JdbcAuditLogStore(app, AuditItDb.transaction(app), table);
        AuditStore<AuditRow> recording = rows -> {
            store.append(rows);
            written.addAll(rows);
        };
        return new DefaultAuditLogger(IDS, new ChainedAppender<>(IDS::nextId, AuditDigest::of, recording,
                Duration.ofSeconds(3)), CLOCK, "sdp-biz-api");
    }

    private List<Stamped<AuditRow>> readBack() {
        LocalDate today = LocalDate.now(AuditItDb.ZONE);
        return AuditItDb.readAuditLog(admin, LOG_TABLE, ENTERPRISE, today.minusDays(1), today.plusDays(2));
    }

    @Test
    void 写进去再读回来_每一项都一样_摘要对得上_链是连续的() {
        logger.run(AuditEvent.of(AuditAction.ROLE_CHANGE).object("ROLE", "31").summary(CONTENT)
                .reason("工单 T-77").refNo("T-77")
                .before(AuditValues.builder().putCodes("权限点", List.of("VIEW")).build()).build(),
                operation -> operation.after(AuditValues.builder().putCodes("权限点", List.of("VIEW", "EXPORT"))
                        .put("单价", "3521.50").build()));
        logger.record(AuditEvent.of(AuditAction.LOGIN).actor(AuditActor.system("it-job")).summary("系统任务").build());

        List<Stamped<AuditRow>> mine = readBack();
        assertThat(mine).hasSize(2).containsExactlyElementsOf(written.subList(0, 2));
        assertThat(mine).allMatch(AuditDigest::matchesLog);
        assertThat(mine.get(0).row().outcome()).isEqualTo("STARTED");
        assertThat(mine.get(1).row().outcome()).isEqualTo("SUCCESS");
        assertThat(mine.get(1).row().summary()).isEqualTo(CONTENT);
        assertThat(mine.get(1).row().afterValue()).isEqualTo("{\"权限点\":\"VIEW,EXPORT\",\"单价\":\"[已屏蔽]\"}");
        assertThat(mine.get(1).row().occurredAt().getNano() % 1_000_000).as("时间精确到毫秒").isZero();

        // 系统任务的那一行记在 0 号企业下，和前两行在同一条链上
        LocalDate today = LocalDate.now(AuditItDb.ZONE);
        List<Stamped<AuditRow>> platform = AuditItDb.readAuditLog(admin, LOG_TABLE, 0L, today.minusDays(1),
                today.plusDays(2));
        assertThat(platform).hasSize(1).containsExactly(written.get(2));
        assertThat(AuditDigest.matchesLog(platform.get(0))).isTrue();
        List<ChainStamp> chain = List.of(mine.get(0).stamp(), mine.get(1).stamp(), platform.get(0).stamp());
        assertThat(chain).extracting(ChainStamp::chainSeq).containsExactly(1L, 2L, 3L);
        assertThat(AuditDigest.firstBreak(chain)).isEmpty();
    }

    @Test
    void 有人直接改了库里的一行_这一行的摘要对不上() {
        logger.record(AuditEvent.of(AuditAction.PARAM_CHANGE).summary("原来的内容").build());
        logger.record(AuditEvent.of(AuditAction.PARAM_CHANGE).summary("没动过的一行").build());

        // 应用账号改不了（见 AuditAccountGrantIT），这里用迁移账号模拟有库管理权限的人动了手脚
        admin.update("UPDATE " + LOG_TABLE + " SET summary = '改过的内容' WHERE enterprise_id = ? AND audit_id = ?",
                ENTERPRISE, written.get(0).row().auditId());

        List<Stamped<AuditRow>> rows = readBack();
        assertThat(AuditDigest.matchesLog(rows.get(0))).isFalse();
        assertThat(AuditDigest.matchesLog(rows.get(1))).isTrue();
    }

    @Test
    void 有人删了链中间的一行_链断开查得出来() {
        for (int i = 0; i < 4; i++) {
            logger.record(AuditEvent.of(AuditAction.PARAM_CHANGE).summary("第 " + i + " 行").build());
        }

        admin.update("DELETE FROM " + LOG_TABLE + " WHERE enterprise_id = ? AND audit_id = ?", ENTERPRISE,
                written.get(1).row().auditId());

        List<ChainStamp> chain = readBack().stream().map(Stamped::stamp).toList();
        assertThat(chain).hasSize(3);
        assertThat(AuditDigest.firstBreak(chain)).hasValueSatisfying(text -> assertThat(text).contains("缺行"));
    }

    @Test
    void 开始行写不进真的库_业务不执行_日志里只有错误号没有内容(CapturedOutput output) {
        DefaultAuditLogger broken = loggerOn("it_audit_no_such_table");
        AtomicBoolean executed = new AtomicBoolean();

        assertThatThrownBy(() -> broken.run(AuditEvent.of(AuditAction.PARAM_CHANGE).summary(CONTENT).build(),
                operation -> executed.set(true)))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(AuditErrorCode.AUDIT_WRITE_FAILED));

        assertThat(executed).isFalse();
        // 1146 是“表不存在”
        assertThat(output.getAll()).contains("操作不执行").contains("错误号 1146").doesNotContain("季度复核");
    }

    @Test
    void 同一行写第二次_库里报主键冲突_认得出来() {
        JdbcAuditLogStore store = new JdbcAuditLogStore(app, AuditItDb.transaction(app), LOG_TABLE);
        logger.record(AuditEvent.of(AuditAction.LOGIN).build());

        assertThatThrownBy(() -> store.append(List.of(written.get(0))))
                .isInstanceOfSatisfying(AuditStoreException.class, e -> {
                    assertThat(e.duplicateKey()).isTrue();
                    assertThat(e.getMessage()).contains("错误号 1062");
                    assertThat(e.getCause()).as("不带原始异常，免得报错里的内容被打进日志").isNull();
                });
        assertThat(readBack()).hasSize(1);
    }

    @Test
    void 一批里有一行进不去_整批都不进去() {
        JdbcAuditLogStore store = new JdbcAuditLogStore(app, AuditItDb.transaction(app), LOG_TABLE);
        logger.record(AuditEvent.of(AuditAction.LOGIN).build());
        Stamped<AuditRow> good = written.get(0);
        AuditRow row = good.row();
        // 这一行的日期在所有月分区之后，库里没有地方放它
        AuditRow noPartition = new AuditRow(row.enterpriseId(), LocalDate.of(2999, 1, 1), row.auditId() + 1,
                row.opId(), row.occurredAt(), row.outcome(), row.category(), row.action(), row.actorType(),
                row.actorSide(), row.actorUserId(), row.actorName(), row.actorRoles(), row.targetEnterpriseId(),
                row.objectType(), row.objectId(), row.summary(), row.reason(), row.refNo(), row.beforeValue(),
                row.afterValue(), row.errorCode(), row.failureReason(), row.requestId(), row.clientIp(),
                row.appName());
        AuditRow another = new AuditRow(row.enterpriseId(), row.auditDate(), row.auditId() + 2, row.opId(),
                row.occurredAt(), row.outcome(), row.category(), row.action(), row.actorType(), row.actorSide(),
                row.actorUserId(), row.actorName(), row.actorRoles(), row.targetEnterpriseId(), row.objectType(),
                row.objectId(), row.summary(), row.reason(), row.refNo(), row.beforeValue(), row.afterValue(),
                row.errorCode(), row.failureReason(), row.requestId(), row.clientIp(), row.appName());

        assertThatThrownBy(() -> store.append(List.of(new Stamped<>(another, good.stamp()),
                new Stamped<>(noPartition, good.stamp()))))
                .isInstanceOfSatisfying(AuditStoreException.class, e -> assertThat(e.duplicateKey()).isFalse());

        assertThat(readBack()).as("只有原来的那一行").hasSize(1);
    }

    // ---------------------------------------------------------------- 和业务库的事务

    private static TransactionTemplate bizTransaction() {
        DriverManagerDataSource biz = new DriverManagerDataSource(AuditItDb.ENV.tidbUrl(SdpDatabase.BIZ),
                SdpApp.BIZ_API.transactionalAccount(),
                AuditItDb.ENV.tidbPassword(SdpApp.BIZ_API.transactionalAccount()));
        return new TransactionTemplate(new DataSourceTransactionManager(biz));
    }

    @Test
    void 在业务库的事务里做_事务提交以后才记成功() {
        bizTransaction().executeWithoutResult(status -> {
            logger.run(AuditEvent.of(AuditAction.POOL_CHANGE).summary("事务里的操作").build(), operation -> { });

            assertThat(readBack()).as("业务库的事务还没有提交").extracting(s -> s.row().outcome())
                    .containsExactly("STARTED");
        });

        assertThat(readBack()).extracting(s -> s.row().outcome()).containsExactly("STARTED", "SUCCESS");
        assertThat(readBack()).allMatch(AuditDigest::matchesLog);
    }

    @Test
    void 在业务库的事务里做_事务回滚了_记失败_留了痕但没做成看得出来() {
        bizTransaction().executeWithoutResult(status -> {
            logger.run(AuditEvent.of(AuditAction.POOL_CHANGE).summary("事务里的操作").build(), operation -> { });
            status.setRollbackOnly();
        });

        List<Stamped<AuditRow>> rows = readBack();
        assertThat(rows).extracting(s -> s.row().outcome()).containsExactly("STARTED", "FAILURE");
        assertThat(rows.get(1).row().failureReason()).isEqualTo("所在的事务已回滚");
        assertThat(rows.get(1).row().opId()).isEqualTo(rows.get(0).row().opId());
    }

    @Test
    void 审计操作里面开的业务库事务被悄悄回滚_方法正常返回_记的是失败() {
        DriverManagerDataSource biz = new DriverManagerDataSource(AuditItDb.ENV.tidbUrl(SdpDatabase.BIZ),
                SdpApp.BIZ_API.transactionalAccount(),
                AuditItDb.ENV.tidbPassword(SdpApp.BIZ_API.transactionalAccount()));
        DataSourceTransactionManager manager = new DataSourceTransactionManager(biz);
        // 应用里这个监听由自动配置挂到业务的事务管理器上，这里照样挂一次
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(SdpAuditAutoConfiguration.class))
                .withBean(SdpAuditStoreAutoConfiguration.AUDIT_LOG_STORE, AuditStore.class, () -> rows -> { })
                .withBean(SdpAuditStoreAutoConfiguration.QUERY_AUDIT_STORE, AuditStore.class, () -> rows -> { })
                .withBean(IdGenerator.class, () -> IDS).withBean("bizTransactionManager",
                        DataSourceTransactionManager.class, () -> manager)
                .run(context -> assertThat(context).hasNotFailed());
        assertThat(manager.getTransactionExecutionListeners()).hasSize(1);

        logger.run(AuditEvent.of(AuditAction.POOL_CHANGE).summary("里面的事务会回滚").build(),
                operation -> new TransactionTemplate(manager).executeWithoutResult(status -> status.setRollbackOnly()));

        List<Stamped<AuditRow>> rows = readBack();
        assertThat(rows).extracting(s -> s.row().outcome()).containsExactly("STARTED", "FAILURE");
        assertThat(rows.get(1).row().failureReason()).isEqualTo("所在的事务已回滚");
    }

    // ---------------------------------------------------------------- 查询审计

    @Test
    void 查询审计攒批写进去再读回来_条数和内容都对_摘要对得上() {
        JdbcQueryAuditStore store = new JdbcQueryAuditStore(app, AuditItDb.transaction(app), QUERY_TABLE);
        List<Stamped<QueryAuditRow>> writtenQueries = new ArrayList<>();
        AuditStore<QueryAuditRow> recording = rows -> {
            store.append(rows);
            writtenQueries.addAll(rows);
        };
        BufferedQueryAuditRecorder recorder = new BufferedQueryAuditRecorder(IDS,
                new ChainedAppender<>(IDS::nextId, AuditDigest::of, recording, Duration.ofSeconds(3)), CLOCK,
                "sdp-upstream-api", 5000, 500, Duration.ofHours(1));
        QueryConditions conditions = QueryConditions.builder().view("REGION_SALES")
                .metrics(List.of("SALES_VOLUME")).dimensions(List.of("REGION", "CATEGORY")).granularity("MONTH")
                .dateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30))
                .filter("REGION", List.of("华东", "华北")).build();

        for (int i = 0; i < 1200; i++) {
            recorder.record(QueryAuditEntry.builder(QueryChannel.MULTIDIM_QUERY, conditions)
                    .includesPrice(i % 10 == 0).buyer(77L).memberVersion("MV-12").paramVersion(3)
                    .cells(120, 18).maskedBreakdown(Map.of("TOO_FEW_ENTERPRISES", 15, "DOMINANCE", 3)).build());
        }
        assertThat(recorder.flush()).isTrue();
        recorder.record(QueryAuditEntry.builder(QueryChannel.EXPORT, conditions).includesPrice(true)
                .cells(120, 18).export("EXP-20261129-01", 102).build());

        LocalDate today = LocalDate.now(AuditItDb.ZONE);
        List<Stamped<QueryAuditRow>> rows = AuditItDb.readQueryAudit(admin, QUERY_TABLE, ENTERPRISE,
                today.minusDays(1), today.plusDays(2));
        assertThat(rows).hasSize(1201).containsExactlyInAnyOrderElementsOf(writtenQueries);
        assertThat(rows).allMatch(AuditDigest::matchesQuery);
        Map<Long, List<ChainStamp>> chains = rows.stream().map(Stamped::stamp)
                .collect(Collectors.groupingBy(ChainStamp::chainId));
        assertThat(chains).hasSize(1);
        List<ChainStamp> chain = chains.values().iterator().next().stream()
                .sorted((a, b) -> Long.compare(a.chainSeq(), b.chainSeq())).toList();
        assertThat(AuditDigest.firstBreak(chain)).isEmpty();
        assertThat(rows.stream().filter(s -> s.row().includesPrice()).count()).isEqualTo(121);
        Stamped<QueryAuditRow> export = rows.stream().filter(s -> s.row().channel().equals("EXPORT")).findFirst()
                .orElseThrow();
        assertThat(export.row().exportNo()).isEqualTo("EXP-20261129-01");
        assertThat(export.row().exportRows()).isEqualTo(102);
        assertThat(export.row().conditions()).contains("\"REGION\":[\"华东\",\"华北\"]");
    }
}
