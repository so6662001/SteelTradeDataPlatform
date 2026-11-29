package com.sdp.common.audit;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.RequestContext;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 取“现在是谁在操作”。审计组件只从这里取，不自己读登录上下文。
 *
 * <p>登录上下文（{@link CurrentUser}）以后增加账号名、姓名这些字段时，只改 {@link #of(CurrentUser)} 这一处。
 */
public final class AuditActors {

    private static final ThreadLocal<AuditActor> BOUND = new ThreadLocal<>();

    private AuditActors() {
    }

    /** 把登录的人变成审计里的操作主体。 */
    public static AuditActor of(CurrentUser user) {
        return new AuditActor(AuditActorType.USER, AuditSide.of(user.side()), user.userId(), user.enterpriseId(),
                user.roles(), accountName(user.account()));
    }

    /** 账号名收成审计里放得下的样子：没有的当空串，太长的截断（操作主体的名字最长 64 个字符，超了会被拒收）。 */
    public static String accountName(String account) {
        return AuditText.limit(account, AuditActor.MAX_NAME);
    }

    /**
     * 现在的操作主体：先看有没有用 {@link #callAs} 明确指定的（系统任务），再看登录的人；都没有就是空。
     */
    public static Optional<AuditActor> current() {
        AuditActor bound = BOUND.get();
        if (bound != null) {
            return Optional.of(bound);
        }
        return RequestContext.currentUser().map(AuditActors::of);
    }

    /**
     * 没有登录上下文的地方（定时任务、消息消费）用：在这段代码里，操作主体就是给定的这一个。
     * 这段代码里调用带 {@link Audited} 注解的方法、调用 {@link AuditLogger}，记的都是它。
     */
    public static <T> T callAs(AuditActor actor, Supplier<T> work) {
        if (actor == null) {
            throw new IllegalArgumentException("操作主体不能为空");
        }
        AuditActor previous = BOUND.get();
        BOUND.set(actor);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                BOUND.remove();
            } else {
                BOUND.set(previous);
            }
        }
    }

    /** 同 {@link #callAs}，没有返回值。 */
    public static void runAs(AuditActor actor, Runnable work) {
        callAs(actor, () -> {
            work.run();
            return null;
        });
    }
}
