package com.sdp.common.audit;

/**
 * 记查询审计。实现在 sdp-audit 模块里，写审计库的 query_audit 表。
 *
 * <p>由聚合引擎在把结果交出去之前统一调用（页面、导出、定时发送、接口四个出口都经过引擎），页面代码不各自调用。
 * 两个方法抛 {@link AuditErrorCode#QUERY_AUDIT_UNAVAILABLE} 时，这一次查询不能把结果交出去。
 */
public interface QueryAuditRecorder {

    /**
     * 记一次查询。量大，先放进内存里的缓冲，攒够一批或者到了时间再写进审计库。
     * 缓冲满了（审计库写不进去、越堆越多）抛 {@link AuditErrorCode#QUERY_AUDIT_UNAVAILABLE}。
     * 出口是导出、定时发送的，结果会离开平台，不攒批，等同 {@link #recordNow}。
     *
     * <p>进程被强行杀掉时，还在缓冲里的记录会丢；正常停机会先写完。
     */
    void record(QueryAuditEntry entry);

    /** 当场写进审计库，写完才返回；写不进去抛 {@link AuditErrorCode#QUERY_AUDIT_UNAVAILABLE}。 */
    void recordNow(QueryAuditEntry entry);
}
