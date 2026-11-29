package com.sdp.audit.persistence.audit;

import com.sdp.audit.AuditStore;
import com.sdp.audit.ChainStamp;
import com.sdp.audit.QueryAuditRow;
import com.sdp.audit.Stamped;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 查询审计存在审计库的 query_audit 表里。只追加。这张表没有放查询结果的列，这里也没有。
 */
public class JdbcQueryAuditStore implements AuditStore<QueryAuditRow> {

    /** 正式的表名。 */
    static final String DEFAULT_TABLE = "query_audit";

    static final List<String> COLUMNS = List.of(
            "enterprise_id", "audit_date", "audit_id", "occurred_at", "outcome", "channel", "includes_price",
            "actor_type", "actor_side", "actor_user_id", "actor_name", "actor_roles", "buyer_id", "member_version",
            "param_version", "view_code", "conditions", "hit_cells", "masked_cells", "masked_breakdown",
            "export_rows", "export_no", "error_code", "request_id", "client_ip", "app_name",
            "chain_id", "chain_seq", "prev_digest", "row_digest", "digest_version");

    private final AppendOnlyTable<QueryAuditRow> table;

    public JdbcQueryAuditStore(JdbcTemplate auditJdbcTemplate, TransactionOperations auditTransaction) {
        this(auditJdbcTemplate, auditTransaction, DEFAULT_TABLE);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    JdbcQueryAuditStore(JdbcTemplate auditJdbcTemplate, TransactionOperations auditTransaction, String table) {
        this.table = new AppendOnlyTable<>(auditJdbcTemplate, auditTransaction, DEFAULT_TABLE, table, COLUMNS,
                JdbcQueryAuditStore::values);
    }

    @Override
    public void append(List<Stamped<QueryAuditRow>> rows) {
        table.append(rows);
    }

    private static Object[] values(Stamped<QueryAuditRow> stamped) {
        QueryAuditRow row = stamped.row();
        ChainStamp stamp = stamped.stamp();
        return new Object[] {
                row.enterpriseId(), row.auditDate(), row.auditId(), row.occurredAt(), row.outcome(), row.channel(),
                row.includesPrice() ? 1 : 0, row.actorType(), row.actorSide(), row.actorUserId(), row.actorName(),
                row.actorRoles(), row.buyerId(), row.memberVersion(), row.paramVersion(), row.viewCode(),
                row.conditions(), row.hitCells(), row.maskedCells(), row.maskedBreakdown(), row.exportRows(),
                row.exportNo(), row.errorCode(), row.requestId(), row.clientIp(), row.appName(),
                stamp.chainId(), stamp.chainSeq(), stamp.prevDigest(), stamp.rowDigest(), stamp.digestVersion()};
    }
}
