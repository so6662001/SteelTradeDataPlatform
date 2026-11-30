package com.sdp.masterdata.change;

import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 包在审计组件外面，记下经过它的每一条留痕内容（影响评估要用里面的摘要和前后值）。
 * delegate 为 null 时只记不写：只给试做用——试做的事务一定回滚，主数据一点没变，不该在审计库里留下“做过”的痕迹。
 * 正式生效时 delegate 是真的审计组件，照常先留痕再动手。
 */
final class CapturingAuditLogger implements AuditLogger {

    private static final AuditOperation NOOP = new AuditOperation() {
        @Override
        public long opId() {
            return 0;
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
        }

        @Override
        public void fail(ErrorCode errorCode) {
        }

        @Override
        public void fail(Throwable error) {
        }
    };

    private final AuditLogger delegate;
    private final ThreadLocal<List<AuditEvent>> captured = ThreadLocal.withInitial(ArrayList::new);

    CapturingAuditLogger(AuditLogger delegate) {
        this.delegate = delegate;
    }

    /** 取走这个线程上到现在为止记下的留痕内容。 */
    List<AuditEvent> drain() {
        List<AuditEvent> events = captured.get();
        captured.remove();
        return events;
    }

    @Override
    public AuditOperation begin(AuditEvent event) {
        captured.get().add(event);
        return delegate == null ? NOOP : delegate.begin(event);
    }

    @Override
    public <T> T call(AuditEvent event, Function<AuditOperation, T> work) {
        captured.get().add(event);
        return delegate == null ? work.apply(NOOP) : delegate.call(event, work);
    }

    @Override
    public void run(AuditEvent event, Consumer<AuditOperation> work) {
        captured.get().add(event);
        if (delegate == null) {
            work.accept(NOOP);
        } else {
            delegate.run(event, work);
        }
    }

    @Override
    public void record(AuditEvent event) {
        captured.get().add(event);
        if (delegate != null) {
            delegate.record(event);
        }
    }

    @Override
    public void recordFailure(AuditEvent event, ErrorCode errorCode) {
        if (delegate != null) {
            delegate.recordFailure(event, errorCode);
        }
    }
}
