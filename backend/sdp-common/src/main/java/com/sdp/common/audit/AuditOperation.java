package com.sdp.common.audit;

import com.sdp.common.error.ErrorCode;

/**
 * 一次已经留了“开始”那一行的操作。做的过程中补上对象标识、前后值，做完报告结果。
 *
 * <p>补的内容只进“结果”那一行；“开始”那一行在动手之前已经写进审计库，不会再变。
 * 结果只认第一次报告的：已经报告过成功或失败，再调用不起作用。
 */
public interface AuditOperation {

    /** 这次操作的标识：“开始”行和“结果”行的 op_id 都是它。 */
    long opId();

    AuditOperation object(String type, String id);

    AuditOperation targetEnterprise(long enterpriseId);

    AuditOperation summary(String summary);

    AuditOperation reason(String reason);

    AuditOperation refNo(String refNo);

    AuditOperation before(AuditValues before);

    AuditOperation after(AuditValues after);

    /**
     * 做成了。当前有数据库事务时，“结果”行等事务结束后按真实结果写：提交了记成功，回滚了记失败。
     */
    void succeed();

    /** 没做成，原因是这个错误码。 */
    void fail(ErrorCode errorCode);

    /**
     * 没做成，原因是这个异常。业务异常记它的错误码和错误码的固定提示；别的异常只记类名，不记异常的详细信息。
     */
    void fail(Throwable error);
}
