package com.sdp.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.audit.AuditTestKit.Ids;
import com.sdp.audit.AuditTestKit.MemoryStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.audit.AuditScope;
import com.sdp.common.audit.AuditSide;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

/**
 * 操作审计的先后和失败时的行为。审计表用内存里的替身，可以安排它哪一次写失败。
 */
@ExtendWith(OutputCaptureExtension.class)
class DefaultAuditLoggerTest {

    private static final String SECRET_TEXT = "只该出现在审计库里的操作内容";

    private final Ids ids = new Ids();
    private final MemoryStore<AuditRow> store = new MemoryStore<>();
    private final DefaultAuditLogger logger = new DefaultAuditLogger(ids,
            AuditTestKit.appender(ids, AuditDigest::of, store), AuditTestKit.CLOCK, "sdp-biz-api",
            List.of(Duration.ofMillis(1), Duration.ofMillis(1)));

    @BeforeEach
    void login() {
        RequestContext.setRequestId("req-0123456789abcdef");
        RequestContext.setCurrentUser(new CurrentUser(7L, null, PortalSide.PLATFORM, Set.of("OPS_LEAD", "AUDITOR")));
    }

    @AfterEach
    void clear() {
        RequestContext.clear();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    private static AuditEvent.Builder paramChange() {
        return AuditEvent.of(AuditAction.PARAM_CHANGE).object("DISCLOSURE_PARAM", "12")
                .summary(SECRET_TEXT).reason("季度复核").refNo("CR-1");
    }

    // ---------------------------------------------------------------- 先后

    @Test
    void 先留痕再动手_动手的时候开始行已经在审计库里() {
        List<String> seenWhileWorking = new ArrayList<>();

        String result = logger.call(paramChange().build(), operation -> {
            store.plainRows().forEach(row -> seenWhileWorking.add(row.outcome()));
            return "done";
        });

        assertThat(result).isEqualTo("done");
        assertThat(seenWhileWorking).containsExactly("STARTED");
        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "SUCCESS");
    }

    @Test
    void 一次操作两行_操作标识相同_等于开始行的行标识_字段齐全() {
        logger.run(paramChange().targetEnterprise(9001L)
                .before(AuditValues.builder().platformParam("最少企业数", "5").build())
                .after(AuditValues.builder().platformParam("最少企业数", "6").build()).build(), operation -> { });

        AuditRow started = store.plainRows().get(0);
        AuditRow finished = store.plainRows().get(1);
        assertThat(started.opId()).isEqualTo(started.auditId()).isEqualTo(finished.opId());
        assertThat(finished.auditId()).isNotEqualTo(started.auditId());
        for (AuditRow row : List.of(started, finished)) {
            assertThat(row.enterpriseId()).as("平台人员没有所属企业，记 0").isZero();
            assertThat(row.auditDate()).isEqualTo(LocalDate.of(2026, 11, 29));
            assertThat(row.occurredAt()).isEqualTo(LocalDateTime.of(2026, 11, 29, 10, 5, 0, 123_000_000));
            assertThat(row.category()).isEqualTo("PARAM_CHANGE");
            assertThat(row.action()).isEqualTo("PARAM_CHANGE");
            assertThat(row.actorType()).isEqualTo("USER");
            assertThat(row.actorSide()).isEqualTo("PLATFORM");
            assertThat(row.actorUserId()).isEqualTo(7L);
            assertThat(row.actorRoles()).isEqualTo("AUDITOR,OPS_LEAD");
            assertThat(row.targetEnterpriseId()).isEqualTo(9001L);
            assertThat(row.objectType()).isEqualTo("DISCLOSURE_PARAM");
            assertThat(row.objectId()).isEqualTo("12");
            assertThat(row.summary()).isEqualTo(SECRET_TEXT);
            assertThat(row.reason()).isEqualTo("季度复核");
            assertThat(row.refNo()).isEqualTo("CR-1");
            assertThat(row.beforeValue()).isEqualTo("{\"最少企业数\":\"5\"}");
            assertThat(row.afterValue()).isEqualTo("{\"最少企业数\":\"6\"}");
            assertThat(row.requestId()).isEqualTo("req-0123456789abcdef");
            assertThat(row.appName()).isEqualTo("sdp-biz-api");
            assertThat(row.errorCode()).isNull();
            assertThat(row.failureReason()).isNull();
        }
        assertThat(store.rows).allMatch(AuditDigest::matchesLog);
        assertThat(AuditDigest.firstBreak(store.rows.stream().map(Stamped::stamp).toList())).isEmpty();
    }

    @Test
    void 做到一半才知道的内容_补进结果行_开始行不变() {
        logger.run(AuditEvent.of(AuditAction.KEY_CREATE).summary("生成密钥").build(), operation -> {
            operation.object("API_KEY", "K-20261129-7c21").refNo("APP-9")
                    .after(AuditValues.builder().keyRef("密钥编号", "K-20261129-7c21").build());
            AuditScope.require().reason("ERP 对接");
        });

        AuditRow started = store.plainRows().get(0);
        AuditRow finished = store.plainRows().get(1);
        assertThat(started.objectId()).isEmpty();
        assertThat(started.afterValue()).isNull();
        assertThat(finished.objectType()).isEqualTo("API_KEY");
        assertThat(finished.objectId()).isEqualTo("K-20261129-7c21");
        assertThat(finished.refNo()).isEqualTo("APP-9");
        assertThat(finished.reason()).isEqualTo("ERP 对接");
        assertThat(finished.afterValue()).isEqualTo("{\"密钥编号\":\"K-20261129-7c21\"}");
    }

    @Test
    void 操作结束以后线程上不再挂着这次操作() {
        logger.run(paramChange().build(), operation -> assertThat(AuditScope.current()).contains(operation));

        assertThat(AuditScope.current()).isEmpty();
    }

    // ---------------------------------------------------------------- 开始行写不进去

    @Test
    void 开始行写不进去_业务不执行_报留痕失败(CapturedOutput output) {
        store.failNext(1);
        AtomicBoolean executed = new AtomicBoolean();

        assertThatThrownBy(() -> logger.run(paramChange().build(), operation -> executed.set(true)))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(AuditErrorCode.AUDIT_WRITE_FAILED));

        assertThat(executed).isFalse();
        assertThat(store.rows).isEmpty();
        assertThat(store.attempts).as("开始行不重试：重试要占着业务线程，直接让调用方稍后再来").isEqualTo(1);
        assertThat(output.getAll()).contains("操作不执行").doesNotContain(SECRET_TEXT).doesNotContain("季度复核");
    }

    @Test
    void 取不到行标识_业务不执行_报留痕失败() {
        ids.broken = true;
        AtomicBoolean executed = new AtomicBoolean();

        assertThatThrownBy(() -> logger.run(paramChange().build(), operation -> executed.set(true)))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode().code()).isEqualTo(5401));

        assertThat(executed).isFalse();
    }

    // ---------------------------------------------------------------- 业务失败

    @Test
    void 业务抛了业务异常_留下开始加失败_记错误码和固定提示_异常原样抛出() {
        BizException failure = new BizException(CommonErrorCode.STATE_CONFLICT, "某某钢贸的申请单已经处理过了");

        assertThatThrownBy(() -> logger.run(paramChange().build(), operation -> {
            throw failure;
        })).isSameAs(failure);

        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "FAILURE");
        AuditRow failed = store.plainRows().get(1);
        assertThat(failed.errorCode()).isEqualTo(3102);
        assertThat(failed.failureReason()).as("只记错误码自带的固定提示，不记这一次异常里的具体文字")
                .isEqualTo(CommonErrorCode.STATE_CONFLICT.message());
    }

    @Test
    void 业务抛了别的异常_只记类名_不记异常里的文字(CapturedOutput output) {
        assertThatThrownBy(() -> logger.run(paramChange().build(), operation -> {
            throw new IllegalStateException("单价 3521.50 超出范围");
        })).isInstanceOf(IllegalStateException.class);

        AuditRow failed = store.plainRows().get(1);
        assertThat(failed.outcome()).isEqualTo("FAILURE");
        assertThat(failed.errorCode()).isEqualTo(5001);
        assertThat(failed.failureReason()).isEqualTo("IllegalStateException");
        assertThat(output.getAll()).doesNotContain("3521.50");
    }

    @Test
    void 自己报告失败_用错误码() {
        AuditOperation operation = logger.begin(paramChange().build());
        operation.fail(CommonErrorCode.FORBIDDEN);

        AuditRow failed = store.plainRows().get(1);
        assertThat(failed.outcome()).isEqualTo("FAILURE");
        assertThat(failed.errorCode()).isEqualTo(1102);
        assertThat(failed.failureReason()).isEqualTo(CommonErrorCode.FORBIDDEN.message());
    }

    @Test
    void 结果只认第一次报告的() {
        AuditOperation operation = logger.begin(paramChange().build());
        operation.succeed();
        operation.fail(CommonErrorCode.FORBIDDEN);
        operation.succeed();
        operation.fail(new IllegalStateException("x"));

        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "SUCCESS");
    }

    // ---------------------------------------------------------------- 结果行写不进去

    @Test
    void 结果行写不进去_重试后仍然不行_不改变业务结果_审计里只有开始(CapturedOutput output) {
        AtomicBoolean executed = new AtomicBoolean();

        String result = logger.call(paramChange().build(), operation -> {
            executed.set(true);
            store.failNext(3);
            return "done";
        });

        assertThat(result).as("业务已经做完，回不去了，照常返回").isEqualTo("done");
        assertThat(executed).isTrue();
        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED");
        assertThat(store.attempts).as("开始 1 次，结果试了 3 次").isEqualTo(4);
        assertThat(output.getAll()).contains("只有“开始”").contains("操作标识 " + store.plainRows().get(0).opId())
                .doesNotContain(SECRET_TEXT);
    }

    @Test
    void 结果行第一次写不进去_重试写进去了() {
        logger.run(paramChange().build(), operation -> store.failNext(1));

        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "SUCCESS");
        // 中间失败过一次，结果行在新的一条链上，两条链各自连续
        assertThat(store.rows.get(1).stamp().chainId()).isNotEqualTo(store.rows.get(0).stamp().chainId());
        assertThat(store.rows.get(1).stamp().chainSeq()).isEqualTo(1L);
    }

    @Test
    void 结果行其实写进去了只是报了错_重试时发现已经在了_不重复写() {
        logger.run(paramChange().build(), operation -> store.writeButReportFailureNext());

        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "SUCCESS");
    }

    @Test
    void 业务失败而且失败行也写不进去_抛出的仍然是业务的异常() {
        IllegalStateException failure = new IllegalStateException("x");

        assertThatThrownBy(() -> logger.run(paramChange().build(), operation -> {
            store.failNext(3);
            throw failure;
        })).isSameAs(failure);

        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED");
    }

    // ---------------------------------------------------------------- 在业务库的事务里

    @Test
    void 在事务里报告成功_等事务提交了才记成功() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        logger.run(paramChange().build(), operation -> { });

        assertThat(store.plainRows()).as("事务还没有结束，不能先说成功").extracting(AuditRow::outcome)
                .containsExactly("STARTED");

        completeTransaction(TransactionSynchronization.STATUS_COMMITTED);
        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "SUCCESS");
    }

    @Test
    void 在事务里报告成功_事务后来回滚了_记失败_看得出留了痕但没做成() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        logger.run(paramChange().build(), operation -> { });
        completeTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);

        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "FAILURE");
        assertThat(store.plainRows().get(1).failureReason()).isEqualTo(DefaultAuditLogger.ROLLED_BACK);
        assertThat(store.plainRows().get(1).opId()).isEqualTo(store.plainRows().get(0).opId());
    }

    @Test
    void 在事务里报告成功_提交结果不确定_记结果不确定() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        logger.run(paramChange().build(), operation -> { });
        completeTransaction(TransactionSynchronization.STATUS_UNKNOWN);

        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "UNKNOWN");
        assertThat(store.plainRows().get(1).failureReason()).isEqualTo(DefaultAuditLogger.COMMIT_UNKNOWN);
    }

    @Test
    void 在事务里业务失败_失败行当场写_不等事务() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertThatThrownBy(() -> logger.run(paramChange().build(), operation -> {
            throw new IllegalStateException("x");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(store.plainRows()).extracting(AuditRow::outcome).containsExactly("STARTED", "FAILURE");
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    @Test
    void 事务结束以后才写的结果行_沿用动手之前取的追踪号和操作主体() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        logger.run(paramChange().build(), operation -> { });

        RequestContext.clear();
        completeTransaction(TransactionSynchronization.STATUS_COMMITTED);

        AuditRow finished = store.plainRows().get(1);
        assertThat(finished.requestId()).isEqualTo("req-0123456789abcdef");
        assertThat(finished.actorUserId()).isEqualTo(7L);
    }

    private static void completeTransaction(int status) {
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        TransactionSynchronizationUtils.invokeAfterCompletion(synchronizations, status);
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    // ---------------------------------------------------------------- 一次记完

    @Test
    void 已经有结果的事一次记完_只有一行_操作标识等于行标识() {
        logger.record(AuditEvent.of(AuditAction.LOGIN).summary("登录").build());

        assertThat(store.plainRows()).hasSize(1);
        AuditRow row = store.plainRows().get(0);
        assertThat(row.outcome()).isEqualTo("SUCCESS");
        assertThat(row.category()).isEqualTo("LOGIN");
        assertThat(row.opId()).isEqualTo(row.auditId());
    }

    @Test
    void 登录失败_没有登录的主体_记失败和错误码() {
        RequestContext.setCurrentUser(null);

        logger.recordFailure(AuditEvent.of(AuditAction.LOGIN).actor(AuditActor.anonymous(AuditSide.DOWNSTREAM))
                .object("ACCOUNT", "13800000000").build(), CommonErrorCode.UNAUTHENTICATED);

        AuditRow row = store.plainRows().get(0);
        assertThat(row.outcome()).isEqualTo("FAILURE");
        assertThat(row.errorCode()).isEqualTo(1101);
        assertThat(row.actorType()).isEqualTo("ANONYMOUS");
        assertThat(row.actorSide()).isEqualTo("DOWNSTREAM");
        assertThat(row.actorUserId()).isZero();
        assertThat(row.enterpriseId()).isZero();
    }

    @Test
    void 一次记完写不进去_报留痕失败_调用方不能接着往下做() {
        store.failNext(1);

        assertThatThrownBy(() -> logger.record(AuditEvent.of(AuditAction.LOGIN).build()))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(AuditErrorCode.AUDIT_WRITE_FAILED));
        assertThat(store.rows).isEmpty();
    }

    // ---------------------------------------------------------------- 谁做的

    @Test
    void 没有登录也没有指定操作主体_按未登录报错_什么都不写_业务不执行() {
        RequestContext.setCurrentUser(null);
        AtomicBoolean executed = new AtomicBoolean();

        assertThatThrownBy(() -> logger.run(paramChange().build(), operation -> executed.set(true)))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));

        assertThat(executed).isFalse();
        assertThat(store.attempts).isZero();
    }

    @Test
    void 定时任务明确指定系统任务_平台级的记在0号企业下() {
        RequestContext.setCurrentUser(null);

        AuditActors.runAs(AuditActor.system("daily-aggregation"),
                () -> logger.run(AuditEvent.of(AuditAction.POOL_CHANGE).targetEnterprise(9001L).build(), op -> { }));

        AuditRow row = store.plainRows().get(1);
        assertThat(row.actorType()).isEqualTo("SYSTEM");
        assertThat(row.actorSide()).isEqualTo("SYSTEM");
        assertThat(row.actorName()).isEqualTo("daily-aggregation");
        assertThat(row.actorUserId()).isZero();
        assertThat(row.enterpriseId()).isZero();
        assertThat(row.targetEnterpriseId()).isEqualTo(9001L);
    }

    @Test
    void 事件里指定的操作主体优先() {
        logger.record(AuditEvent.of(AuditAction.DATA_EXPORT)
                .actor(AuditActor.systemOnBehalfOf(9002L, "scheduled-delivery")).build());

        AuditRow row = store.plainRows().get(0);
        assertThat(row.enterpriseId()).isEqualTo(9002L);
        assertThat(row.targetEnterpriseId()).as("没有另外指定，被操作的就是自己企业的数据").isEqualTo(9002L);
        assertThat(row.actorName()).isEqualTo("scheduled-delivery");
    }

    @Test
    void 企业端的人_记在自己企业名下_没有另外指定时被操作的也是自己企业() {
        RequestContext.setCurrentUser(new CurrentUser(501L, 9001L, PortalSide.DOWNSTREAM, Set.of("ENT_ADMIN")));

        logger.record(AuditEvent.of(AuditAction.ROLE_CHANGE).object("USER", 502L).build());

        AuditRow row = store.plainRows().get(0);
        assertThat(row.enterpriseId()).isEqualTo(9001L);
        assertThat(row.targetEnterpriseId()).isEqualTo(9001L);
        assertThat(row.actorSide()).isEqualTo("DOWNSTREAM");
        assertThat(row.actorUserId()).isEqualTo(501L);
        assertThat(row.objectId()).isEqualTo("502");
    }

    // ---------------------------------------------------------------- 不该记的

    @Test
    void 密钥和口令到不了审计行_价格金额数量客户只留下变过() {
        logger.run(AuditEvent.of(AuditAction.KEY_ROTATE).object("API_KEY", "K-20261129-7c21")
                .before(AuditValues.builder().keyRef("密钥编号", "K-20261101-11aa").put("appSecret", "sk_old_secret")
                        .build())
                .after(AuditValues.builder().keyRef("密钥编号", "K-20261129-7c21").put("appSecret", "sk_new_secret")
                        .put("单价", "3521.50").put("客户名称", "华东某某钢贸").put("数量", 1200L).build())
                .build(), operation -> { });

        for (AuditRow row : store.plainRows()) {
            String all = row.beforeValue() + row.afterValue();
            assertThat(all).doesNotContain("sk_old_secret").doesNotContain("sk_new_secret")
                    .doesNotContain("3521").doesNotContain("华东某某钢贸").doesNotContain("1200");
            assertThat(row.afterValue()).contains("K-20261129-7c21").contains(AuditValues.MASKED);
        }
    }

    @Test
    void 存不进数据库的字符在算摘要之前就换掉了() {
        logger.record(AuditEvent.of(AuditAction.PARAM_CHANGE).summary("a\u0000b\uD83Dc").build());

        AuditRow row = store.plainRows().get(0);
        assertThat(row.summary()).isEqualTo("a?b?c");
        assertThat(AuditDigest.matchesLog(store.rows.get(0))).isTrue();
    }

    @Test
    void 成功的路上组件自己不打带内容的日志(CapturedOutput output) {
        logger.run(paramChange().before(AuditValues.builder().put("状态", "只在前后值里的字").build()).build(),
                operation -> { });

        assertThat(output.getAll()).doesNotContain(SECRET_TEXT).doesNotContain("只在前后值里的字")
                .doesNotContain("季度复核");
    }
}
