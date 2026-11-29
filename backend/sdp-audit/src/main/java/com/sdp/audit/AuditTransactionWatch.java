package com.sdp.audit;

import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditScope;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;

/**
 * 盯着审计操作里面开的事务，把它最后的结果告诉正在进行的那一次审计操作。
 * 事务被悄悄回滚（代码把它标成“只能回滚”，方法却正常返回）时，方法的调用方看不出来，
 * 靠这里才不会把没做成的事记成“成功”；提交时出错、不知道提交了没有的，也靠这里记成“结果不确定”。
 *
 * <p>挂在业务库、明细库、数据池结果库的事务管理器上（审计库自己的不挂）。
 * 只管“审计操作开始以后才开的事务”；审计操作本身在一个更外层的事务里时，由事务同步回调处理，见 {@link DefaultAuditLogger}。
 */
final class AuditTransactionWatch implements TransactionExecutionListener {

    /** 审计操作要听的事务动静。 */
    interface Listener {

        void transactionBegan(TransactionExecution transaction);

        /**
         * @param outcome 提交了是成功；回滚了是失败；提交时出错、不知道提交了没有是结果不确定
         */
        void transactionEnded(TransactionExecution transaction, AuditOutcome outcome);
    }

    static final AuditTransactionWatch INSTANCE = new AuditTransactionWatch();

    private AuditTransactionWatch() {
    }

    @Override
    public void afterBegin(TransactionExecution transaction, Throwable beginFailure) {
        if (beginFailure == null && AuditScope.current().orElse(null) instanceof Listener listener) {
            listener.transactionBegan(transaction);
        }
    }

    @Override
    public void afterCommit(TransactionExecution transaction, Throwable commitFailure) {
        if (AuditScope.current().orElse(null) instanceof Listener listener) {
            listener.transactionEnded(transaction,
                    commitFailure == null ? AuditOutcome.SUCCESS : AuditOutcome.UNKNOWN);
        }
    }

    @Override
    public void afterRollback(TransactionExecution transaction, Throwable rollbackFailure) {
        if (AuditScope.current().orElse(null) instanceof Listener listener) {
            listener.transactionEnded(transaction, AuditOutcome.FAILURE);
        }
    }
}
