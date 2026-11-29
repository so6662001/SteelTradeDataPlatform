package com.sdp.common.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 给一个方法加审计：调用之前写“开始”，返回后写“成功”，抛异常写“失败”并把异常原样抛出。
 *
 * <p>只对 Spring 管理的对象从外面调进来的公开方法起作用（和 {@code @Transactional} 一样，同一个类里互相调用不经过它）。
 * “开始”那一行写不进去时方法不执行。和 {@code @Transactional} 放在同一个方法上时，审计在事务外面：
 * 事务提交了才记成功；方法正常返回但事务被标成了只能回滚的记失败；提交时出错、不知道提交了没有的记结果不确定。
 *
 * <p>{@link #objectId}、{@link #targetEnterpriseId}、{@link #reason}、{@link #refNo} 是表达式（SpEL），
 * 用 {@code #参数名} 或 {@code #p0} 取方法的参数，例如 {@code "#command.roleId()"}；留空就是不填。
 * 表达式在方法执行之前算，算不出来方法不执行。方法做到一半才知道的内容（新生成的标识、前后值），
 * 在方法里用 {@link AuditScope#require()} 补。
 *
 * <p>操作主体取现在登录的人；定时任务、消息消费里用 {@link AuditActors#runAs} 指定系统任务。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Audited {

    AuditAction action();

    /** 对象类型，固定的文字，例如 ROLE、API_KEY、DISCLOSURE_PARAM。 */
    String objectType() default "";

    /** 对象标识，表达式。密钥操作只能是密钥的编号。 */
    String objectId() default "";

    /** 被操作的数据属于哪家企业，表达式，结果是企业标识。平台人员动某一家企业的数据时要填。 */
    String targetEnterpriseId() default "";

    /** 操作内容，固定的文字。 */
    String summary() default "";

    /** 依据或事由，表达式。 */
    String reason() default "";

    /** 关联单号，表达式。 */
    String refNo() default "";
}
