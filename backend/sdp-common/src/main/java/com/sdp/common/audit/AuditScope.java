package com.sdp.common.audit;

import java.util.Optional;

/**
 * 当前线程上正在进行的那一次审计操作。带 {@link Audited} 注解的方法里用它补充对象标识和前后值：
 *
 * <pre>
 * AuditScope.require().object("ROLE", roleId).before(before).after(after);
 * </pre>
 *
 * 嵌套时取到的是最里面的那一次。换了线程取不到。
 */
public final class AuditScope {

    private static final ThreadLocal<AuditOperation> CURRENT = new ThreadLocal<>();

    private AuditScope() {
    }

    public static Optional<AuditOperation> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** 当前的审计操作；不在审计操作里时抛异常，说明代码放错了地方。 */
    public static AuditOperation require() {
        AuditOperation operation = CURRENT.get();
        if (operation == null) {
            throw new IllegalStateException("当前不在审计操作里：方法要带 @Audited，或者在 AuditLogger.call、run 里调用");
        }
        return operation;
    }

    /** 给审计组件用：把一次操作挂到当前线程上，用完关闭。业务代码不用调用。 */
    public static Binding bind(AuditOperation operation) {
        AuditOperation previous = CURRENT.get();
        CURRENT.set(operation);
        return () -> {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        };
    }

    /** {@link #bind} 的返回值，关闭时恢复成挂上去之前的样子。 */
    @FunctionalInterface
    public interface Binding extends AutoCloseable {

        @Override
        void close();
    }
}
