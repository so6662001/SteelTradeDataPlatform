package com.sdp.common.audit;

import com.sdp.common.error.ErrorCode;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 记一条操作审计。实现在 sdp-audit 模块里，写审计库。
 *
 * <p>审计库和业务库是两个库，不在一个事务里，所以先后是定死的：<b>先留痕，再动手</b>。
 * <ul>
 *   <li>动手之前写一行“开始”。这一行写不进去，抛 {@link AuditErrorCode#AUDIT_WRITE_FAILED}，操作不执行；</li>
 *   <li>做完再写一行“结果”（成功、失败、结果不确定）。这一行写不进去只打错误日志，不改变业务结果：
 *       业务已经做完，回不去了。审计里留下“只有开始、没有结果”，意思是结果没有记下来。</li>
 * </ul>
 * 所以不会有“做了却没有留痕”，会有“留了痕却没有做成”：看得出来，“开始”行后面跟的是失败，或者后面什么都没有。
 *
 * <p>“成功”是按业务库事务的真实结果记的，不是按方法有没有抛异常：
 * <ul>
 *   <li>审计操作在一个事务里面：等这个事务结束，提交了记成功，回滚了记失败，提交时出错记结果不确定；</li>
 *   <li>事务在审计操作里面开（{@link #call}、{@link #run}、{@link Audited} 的范围内）：事务回滚了
 *       （包括代码把它标成只能回滚、方法却正常返回的情况）记失败，提交时出错记结果不确定。
 *       回滚后重做并提交了的，以最后一次为准；</li>
 *   <li>用 {@link #begin} 自己管开始和结束的：事务回滚了要自己调用 {@link AuditOperation#fail}。</li>
 * </ul>
 *
 * <p>操作主体默认取现在登录的人；没有登录上下文的地方（定时任务、消息消费）要在
 * {@link AuditEvent.Builder#actor} 里指定，或者用 {@link AuditActors#runAs} 包起来，否则抛“未登录”，操作不执行。
 */
public interface AuditLogger {

    /**
     * 动手之前调用：写“开始”那一行。返回的对象用来补充内容、报告结果。
     * 调用的人要保证最后一定调用 {@link AuditOperation#succeed()} 或 {@link AuditOperation#fail}；
     * 图省事用 {@link #call} 或 {@link #run}。
     */
    AuditOperation begin(AuditEvent event);

    /**
     * 包住一段操作：先写“开始”，执行，抛了异常记失败，没抛按事务的真实结果记，异常原样抛出。
     * 执行期间可以用传进来的对象、或者 {@link AuditScope#current()} 补充对象标识和前后值。
     */
    <T> T call(AuditEvent event, Function<AuditOperation, T> work);

    /** 同 {@link #call}，没有返回值。 */
    void run(AuditEvent event, Consumer<AuditOperation> work);

    /**
     * 记一件已经有结果的事，只写一行（成功）。用在登录成功这类没有“动手之前”的事上：
     * 先调用它，再把结果告诉对方；写不进去抛 {@link AuditErrorCode#AUDIT_WRITE_FAILED}。
     */
    void record(AuditEvent event);

    /** 记一件失败了的事，只写一行（失败）。例如登录失败、越权被拒绝。 */
    void recordFailure(AuditEvent event, ErrorCode errorCode);
}
