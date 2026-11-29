package com.sdp.audit.persistence.audit;

import com.sdp.audit.AuditRow;
import com.sdp.audit.AuditStore;
import com.sdp.audit.ChainStamp;
import com.sdp.audit.Stamped;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 操作审计存在审计库的 audit_log 表里。只追加。
 */
public class JdbcAuditLogStore implements AuditStore<AuditRow> {

    /** 正式的表名。 */
    static final String DEFAULT_TABLE = "audit_log";

    static final List<String> COLUMNS = List.of(
            "enterprise_id", "audit_date", "audit_id", "op_id", "occurred_at", "outcome", "category", "action",
            "actor_type", "actor_side", "actor_user_id", "actor_name", "actor_roles", "target_enterprise_id",
            "object_type", "object_id", "summary", "reason", "ref_no", "before_value", "after_value", "error_code",
            "failure_reason", "request_id", "client_ip", "app_name",
            "chain_id", "chain_seq", "prev_digest", "row_digest", "digest_version");

    private final AppendOnlyTable<AuditRow> table;

    public JdbcAuditLogStore(JdbcTemplate auditJdbcTemplate, TransactionOperations auditTransaction) {
        this(auditJdbcTemplate, auditTransaction, DEFAULT_TABLE);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    JdbcAuditLogStore(JdbcTemplate auditJdbcTemplate, TransactionOperations auditTransaction, String table) {
        this.table = new AppendOnlyTable<>(auditJdbcTemplate, auditTransaction, DEFAULT_TABLE, table, COLUMNS,
                JdbcAuditLogStore::values);
    }

    @Override
    public void append(List<Stamped<AuditRow>> rows) {
        table.append(rows);
    }

    private static Object[] values(Stamped<AuditRow> stamped) {
        AuditRow row = stamped.row();
        ChainStamp stamp = stamped.stamp();
        return new Object[] {
                row.enterpriseId(), row.auditDate(), row.auditId(), row.opId(), row.occurredAt(), row.outcome(),
                row.category(), row.action(), row.actorType(), row.actorSide(), row.actorUserId(), row.actorName(),
                row.actorRoles(), row.targetEnterpriseId(), row.objectType(), row.objectId(), row.summary(),
                row.reason(), row.refNo(), row.beforeValue(), row.afterValue(), row.errorCode(),
                row.failureReason(), row.requestId(), row.clientIp(), row.appName(),
                stamp.chainId(), stamp.chainSeq(), stamp.prevDigest(), stamp.rowDigest(), stamp.digestVersion()};
    }
}
