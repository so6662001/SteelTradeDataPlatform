package com.sdp.common.auth.event;

import java.util.function.Supplier;

/**
 * 接收需要留痕的事。登记成 Bean 就能收到全部事件。
 *
 * <p>实现里抛出的异常会原样抛给触发这件事的地方：留痕写不进去时，登录、切换身份这样的操作跟着失败，不会悄悄漏记。
 * 被拒绝类的事件（请求本来就没有放行）要不要因为留痕失败而换一种失败，由实现自己决定；
 * 审计的实现（{@link AuditingSecurityEventListener}）不换，只打错误日志。
 */
public interface SecurityEventListener {

    void onEvent(SecurityEvent event);

    /**
     * 这件事带着一个要动手做的动作。默认是先收到事件、再执行动作；
     * 需要“先留痕再动手、做完按结果再记一行”的实现覆盖它，把动作包起来。
     *
     * @return 动作的返回值
     */
    default <T> T around(SecurityEvent event, Supplier<T> work) {
        onEvent(event);
        return work.get();
    }
}
