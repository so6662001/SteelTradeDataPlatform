package com.sdp.testsupport.audit;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 放在内存里的审计：把要写的行记下来，先后和真的实现一样（先“开始”，做完再记结果）。
 * {@link #failWrites} 以后每次写入都按“审计库写不进去”报错，用来测留痕失败时各处的行为。
 */
public final class InMemoryAuditLogger implements AuditLogger {

    /** 一行审计。errorCode 只有失败的行有。 */
    public record Row(long opId, AuditOutcome outcome, AuditEvent event, AuditActor actor, Integer errorCode) {

        /** 这一行里会落库的全部文字，用来确认某段原文（登录凭据、对方填的地址）没有混进去。 */
        public String text() {
            return String.join("|", actor.name(), String.join(",", actor.roles()), event.objectType(),
                    event.objectId(), event.summary(), event.reason(), event.refNo(), event.before().toJson(),
                    event.after().toJson());
        }
    }

    private final List<Row> rows = new CopyOnWriteArrayList<>();
    private final AtomicLong opIds = new AtomicLong();
    private volatile boolean failing;
    private volatile int attempts;

    public List<Row> rows() {
        return rows;
    }

    public List<Row> of(AuditAction action) {
        return rows.stream().filter(row -> row.event().action() == action).toList();
    }

    /** 全部行的文字，见 {@link Row#text()}。 */
    public String text() {
        return rows.stream().map(Row::text).collect(Collectors.joining("\n"));
    }

    /** 包括写不进去的在内，一共试着写了几次。 */
    public int attempts() {
        return attempts;
    }

    public void failWrites(boolean failing) {
        this.failing = failing;
    }

    public void clear() {
        rows.clear();
        failing = false;
        attempts = 0;
    }

    @Override
    public AuditOperation begin(AuditEvent event) {
        AuditActor actor = actorOf(event);
        long opId = opIds.incrementAndGet();
        write(new Row(opId, AuditOutcome.STARTED, event, actor, null));
        return new Operation(opId, event, actor);
    }

    @Override
    public <T> T call(AuditEvent event, Function<AuditOperation, T> work) {
        AuditOperation operation = begin(event);
        T result;
        try {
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
        write(new Row(opIds.incrementAndGet(), AuditOutcome.SUCCESS, event, actorOf(event), null));
    }

    @Override
    public void recordFailure(AuditEvent event, ErrorCode errorCode) {
        write(new Row(opIds.incrementAndGet(), AuditOutcome.FAILURE, event, actorOf(event), errorCode.code()));
    }

    private void write(Row row) {
        attempts++;
        if (failing) {
            throw new BizException(AuditErrorCode.AUDIT_WRITE_FAILED);
        }
        rows.add(row);
    }

    private static AuditActor actorOf(AuditEvent event) {
        if (event.actor() != null) {
            return event.actor();
        }
        return AuditActors.current().orElseThrow(() -> new BizException(CommonErrorCode.UNAUTHENTICATED));
    }

    private final class Operation implements AuditOperation {

        private final long opId;
        private final AuditEvent event;
        private final AuditActor actor;
        private boolean reported;

        Operation(long opId, AuditEvent event, AuditActor actor) {
            this.opId = opId;
            this.event = event;
            this.actor = actor;
        }

        @Override
        public long opId() {
            return opId;
        }

        @Override
        public AuditOperation object(String type, String id) {
            return this;
        }

        @Override
        public AuditOperation targetEnterprise(long enterpriseId) {
            return this;
        }

        @Override
        public AuditOperation summary(String summary) {
            return this;
        }

        @Override
        public AuditOperation reason(String reason) {
            return this;
        }

        @Override
        public AuditOperation refNo(String refNo) {
            return this;
        }

        @Override
        public AuditOperation before(AuditValues before) {
            return this;
        }

        @Override
        public AuditOperation after(AuditValues after) {
            return this;
        }

        @Override
        public void succeed() {
            result(AuditOutcome.SUCCESS, null);
        }

        @Override
        public void fail(ErrorCode errorCode) {
            result(AuditOutcome.FAILURE, errorCode.code());
        }

        @Override
        public void fail(Throwable error) {
            result(AuditOutcome.FAILURE, error instanceof BizException biz ? biz.errorCode().code()
                    : CommonErrorCode.INTERNAL_ERROR.code());
        }

        /** “结果”行写不进去不改变业务结果，和真的实现一样。 */
        private void result(AuditOutcome outcome, Integer errorCode) {
            if (reported) {
                return;
            }
            reported = true;
            try {
                write(new Row(opId, outcome, event, actor, errorCode));
            } catch (BizException ignored) {
                // 真的实现在这里只打错误日志
            }
        }
    }
}
