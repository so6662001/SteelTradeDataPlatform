package com.sdp.common.auth.event;

/**
 * 接收需要留痕的事。审计组件（T-M0-10）接进来时，实现这个接口并登记成 Bean，就能收到全部事件。
 *
 * <p>实现里抛出的异常会原样抛给触发这件事的地方：留痕写不进去时，登录、切换身份这样的操作跟着失败，不会悄悄漏记。
 */
public interface SecurityEventListener {

    void onEvent(SecurityEvent event);
}
