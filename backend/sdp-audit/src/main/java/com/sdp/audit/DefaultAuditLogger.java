package com.sdp.audit;

import com.sdp.audit.AuditRows.Content;
import com.sdp.audit.AuditRows.Origin;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditScope;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.id.IdGenerator;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 操作审计的实现：先写“开始”，做完再写“结果”，先后和失败时的行为见 {@link AuditLogger} 的说明。
 *
 * <p>这个类自己打的日志只有动作、操作标识、结果和失败的类别，不打操作内容、事由和前后值。
 */
public final class DefaultAuditLogger implements AuditLogger {

    private static final Logger log = LoggerFactory.getLogger(DefaultAuditLogger.class);

    /** “结果”行写不进去时，隔这么久再试。试完还不行就放弃，只留错误日志。 */
    private static final List<Duration> RESULT_RETRY_DELAYS = List.of(Duration.ofMillis(50), Duration.ofMillis(200));

    static final String ROLLED_BACK = "所在的事务已回滚";
    static final String COMMIT_UNKNOWN = "所在的事务提交结果不确定";

    private final IdGenerator ids;
    private final ChainedAppender<AuditRow> appender;
    private final AuditRows rows;
    private final List<Duration> resultRetryDelays;

    public DefaultAuditLogger(IdGenerator ids, ChainedAppender<AuditRow> appender, Clock clock, String appName) {
        this(ids, appender, clock, appName, RESULT_RETRY_DELAYS);
    }

    DefaultAuditLogger(IdGenerator ids, ChainedAppender<AuditRow> appender, Clock clock, String appName,
            List<Duration> resultRetryDelays) {
        this.ids = ids;
        this.appender = appender;
        this.rows = new AuditRows(clock, appName);
        this.resultRetryDelays = resultRetryDelays;
    }

    @Override
    public AuditOperation begin(AuditEvent event) {
        AuditActor actor = actorOf(event);
        Origin origin = Origin.current();
        Content content = contentOf(event);
        long opId;
        try {
            opId = ids.nextId();
            appender.append(List.of(rows.log(opId, opId, AuditOutcome.STARTED, event.action(), actor, content, origin,
                    null, null)));
        } catch (RuntimeException e) {
            log.error("审计的“开始”行没有写进去，操作不执行。动作 {}，原因 {}", event.action(), describe(e));
            throw new BizException(AuditErrorCode.AUDIT_WRITE_FAILED);
        }
        return new Operation(opId, event.action(), actor, origin, content);
    }

    @Override
    public <T> T call(AuditEvent event, Function<AuditOperation, T> work) {
        AuditOperation operation = begin(event);
        T result;
        try (AuditScope.Binding ignored = AuditScope.bind(operation)) {
            result = work.apply(operation);
        } catch (RuntimeException | Error e) {
            operation.fail(e);
            throw e;
        }
        operation.succeed();
        return result;
    }

    @Override
    public void run(AuditEvent event, Consumer<AuditOperation> work) {
        call(event, operation -> {
            work.accept(operation);
            return null;
        });
    }

    @Override
    public void record(AuditEvent event) {
        recordOnce(event, AuditOutcome.SUCCESS, null, null);
    }

    @Override
    public void recordFailure(AuditEvent event, ErrorCode errorCode) {
        recordOnce(event, AuditOutcome.FAILURE, errorCode.code(), errorCode.message());
    }

    private void recordOnce(AuditEvent event, AuditOutcome outcome, Integer errorCode, String failureReason) {
        AuditActor actor = actorOf(event);
        try {
            long id = ids.nextId();
            appender.append(List.of(rows.log(id, id, outcome, event.action(), actor, contentOf(event),
                    Origin.current(), errorCode, failureReason)));
        } catch (RuntimeException e) {
            log.error("审计没有写进去。动作 {}，结果 {}，原因 {}", event.action(), outcome, describe(e));
            throw new BizException(AuditErrorCode.AUDIT_WRITE_FAILED);
        }
    }

    /** 没有明确指定、也没有登录的人：不知道是谁就不让做，按“未登录”报错。 */
    private static AuditActor actorOf(AuditEvent event) {
        if (event.actor() != null) {
            return event.actor();
        }
        return AuditActors.current().orElseThrow(() -> new BizException(CommonErrorCode.UNAUTHENTICATED));
    }

    private static Content contentOf(AuditEvent event) {
        return new Content(event.objectType(), event.objectId(), event.targetEnterpriseId(), event.summary(),
                event.reason(), event.refNo(), event.before(), event.after());
    }

    /** 日志里能写的失败原因：自己的异常带的是收拾过的说明，别的异常只写类名。 */
    static String describe(Throwable error) {
        if (error instanceof AuditStoreException) {
            return error.getMessage();
        }
        return error.getClass().getSimpleName();
    }

    private void writeResult(Operation operation, AuditOutcome outcome, Integer errorCode, String failureReason) {
        Long auditId = null;
        RuntimeException last = null;
        for (int attempt = 0; attempt <= resultRetryDelays.size(); attempt++) {
            if (attempt > 0 && !pause(resultRetryDelays.get(attempt - 1))) {
                break;
            }
            try {
                if (auditId == null) {
                    auditId = ids.nextId();
                }
                appender.append(List.of(rows.log(auditId, operation.opId, outcome, operation.action, operation.actor,
                        operation.content(), operation.origin, errorCode, failureReason)));
                return;
            } catch (AuditStoreException e) {
                if (e.duplicateKey() && attempt > 0) {
                    // 上一次其实写进去了，只是没有收到答复
                    return;
                }
                last = e;
            } catch (RuntimeException e) {
                last = e;
            }
        }
        log.error("审计的“结果”行没有写进去，审计库里这次操作只有“开始”。动作 {}，操作标识 {}，结果 {}，原因 {}",
                operation.action, operation.opId, outcome, last == null ? "线程被中断" : describe(last));
    }

    private static boolean pause(Duration delay) {
        try {
            Thread.sleep(delay.toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private final class Operation implements AuditOperation, AuditTransactionWatch.Listener {

        private final long opId;
        private final AuditAction action;
        private final AuditActor actor;
        private final Origin origin;
        private final AtomicBoolean reported = new AtomicBoolean();

        private String objectType;
        private String objectId;
        private Long targetEnterpriseId;
        private String summary;
        private String reason;
        private String refNo;
        private AuditValues before;
        private AuditValues after;

        /** 这次操作里面开的、还没有结束的最外层事务。里面再套的独立事务不看。 */
        private TransactionExecution watched;
        /** 这次操作里面开的最外层事务里，最近结束的那一个的结果；没有开过事务是空。 */
        private AuditOutcome lastTransaction;

        Operation(long opId, AuditAction action, AuditActor actor, Origin origin, Content content) {
            this.opId = opId;
            this.action = action;
            this.actor = actor;
            this.origin = origin;
            this.objectType = content.objectType();
            this.objectId = content.objectId();
            this.targetEnterpriseId = content.targetEnterpriseId();
            this.summary = content.summary();
            this.reason = content.reason();
            this.refNo = content.refNo();
            this.before = content.before();
            this.after = content.after();
        }

        /** 借 {@link AuditEvent} 把各项按同一套长度规则收好。 */
        Content content() {
            AuditEvent.Builder builder = AuditEvent.of(action).object(objectType, objectId).summary(summary)
                    .reason(reason).refNo(refNo).before(before).after(after);
            if (targetEnterpriseId != null) {
                builder.targetEnterprise(targetEnterpriseId);
            }
            return contentOf(builder.build());
        }

        @Override
        public long opId() {
            return opId;
        }

        @Override
        public AuditOperation object(String type, String id) {
            this.objectType = type;
            this.objectId = id;
            return this;
        }

        @Override
        public AuditOperation targetEnterprise(long enterpriseId) {
            this.targetEnterpriseId = enterpriseId;
            return this;
        }

        @Override
        public AuditOperation summary(String summary) {
            this.summary = summary;
            return this;
        }

        @Override
        public AuditOperation reason(String reason) {
            this.reason = reason;
            return this;
        }

        @Override
        public AuditOperation refNo(String refNo) {
            this.refNo = refNo;
            return this;
        }

        @Override
        public AuditOperation before(AuditValues before) {
            this.before = before;
            return this;
        }

        @Override
        public AuditOperation after(AuditValues after) {
            this.after = after;
            return this;
        }

        @Override
        public void succeed() {
            if (!reported.compareAndSet(false, true)) {
                return;
            }
            if (TransactionSynchronizationManager.isSynchronizationActive()
                    && TransactionSynchronizationManager.isActualTransactionActive()) {
                // 业务库的事务还没有结束，现在说“成功”为时过早：等它结束，按真实的结果记
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == STATUS_COMMITTED) {
                            writeResult(Operation.this, AuditOutcome.SUCCESS, null, null);
                        } else if (status == STATUS_ROLLED_BACK) {
                            writeResult(Operation.this, AuditOutcome.FAILURE, null, ROLLED_BACK);
                        } else {
                            writeResult(Operation.this, AuditOutcome.UNKNOWN, null, COMMIT_UNKNOWN);
                        }
                    }
                });
                return;
            }
            if (lastTransaction == AuditOutcome.FAILURE) {
                // 方法正常返回了，但它里面的事务没有提交（被标成了只能回滚）：数据没有改成，不能记成功
                writeResult(this, AuditOutcome.FAILURE, null, ROLLED_BACK);
            } else if (lastTransaction == AuditOutcome.UNKNOWN) {
                writeResult(this, AuditOutcome.UNKNOWN, null, COMMIT_UNKNOWN);
            } else {
                writeResult(this, AuditOutcome.SUCCESS, null, null);
            }
        }

        @Override
        public void transactionBegan(TransactionExecution transaction) {
            if (watched == null && !reported.get()) {
                watched = transaction;
            }
        }

        @Override
        public void transactionEnded(TransactionExecution transaction, AuditOutcome outcome) {
            if (watched == transaction) {
                watched = null;
                // 回滚以后又重做并提交了的，以最后一次为准
                lastTransaction = outcome;
            }
        }

        @Override
        public void fail(ErrorCode errorCode) {
            if (reported.compareAndSet(false, true)) {
                writeResult(this, AuditOutcome.FAILURE, errorCode.code(), errorCode.message());
            }
        }

        @Override
        public void fail(Throwable error) {
            if (lastTransaction == AuditOutcome.UNKNOWN) {
                // 异常是提交时抛出来的，数据可能已经改了：不能说失败
                if (reported.compareAndSet(false, true)) {
                    writeResult(this, AuditOutcome.UNKNOWN, null, COMMIT_UNKNOWN);
                }
            } else if (error instanceof BizException biz) {
                fail(biz.errorCode());
            } else if (reported.compareAndSet(false, true)) {
                writeResult(this, AuditOutcome.FAILURE, CommonErrorCode.INTERNAL_ERROR.code(),
                        error.getClass().getSimpleName());
            }
        }
    }
}
