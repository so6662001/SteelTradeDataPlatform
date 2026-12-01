package com.sdp.app.gateway.persistence.biz;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 网关受理时要看的两张企业表，只读：下游板块状态 enterprise_downstream_status、限流配额 enterprise_ingest_quota。
 * 都是按企业标识的主键点查。
 *
 * <p>为什么不引用 sdp-enterprise 里现成的读取入口：那个模块带着企业档案（企业名称、统一社会信用代码）的访问代码，
 * 引用它就把这些代码带进了网关的类路径。网关的数据库账号对这两张表只有查询权限，对企业档案没有任何权限。
 */
public class JdbcEnterpriseGateStore {

    public static final String DEFAULT_STATUS = "enterprise_downstream_status";
    public static final String DEFAULT_QUOTA = "enterprise_ingest_quota";

    private final JdbcTemplate jdbcTemplate;
    private final String statusSql;
    private final String quotaSql;

    public JdbcEnterpriseGateStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_STATUS, DEFAULT_QUOTA);
    }

    /** 表名可以换，只是为了集成测试能用 it_ 开头的临时表。 */
    public JdbcEnterpriseGateStore(JdbcTemplate bizJdbcTemplate, String status, String quota) {
        this.jdbcTemplate = bizJdbcTemplate;
        this.statusSql = "SELECT status FROM " + status + " WHERE enterprise_id = ?";
        this.quotaSql = "SELECT rate_per_minute, batch_max_rows FROM " + quota + " WHERE enterprise_id = ?";
    }

    /** 运营给一家企业单独定的配额，没定的那一项是 null。 */
    public record QuotaOverride(Integer ratePerMinute, Integer batchMaxRows) {
    }

    /** 企业的下游板块状态（ONBOARDING、NORMAL、PAUSED、EXITING、EXITED）；没有这家企业的行为空。 */
    public Optional<String> statusOf(long enterpriseId) {
        List<String> rows = jdbcTemplate.queryForList(statusSql, String.class, enterpriseId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 运营单独定的配额；没有这家企业的行为空（全部跟随平台默认值）。 */
    public Optional<QuotaOverride> quotaOf(long enterpriseId) {
        List<QuotaOverride> rows = jdbcTemplate.query(quotaSql, (rs, rowNum) -> new QuotaOverride(
                (Integer) rs.getObject("rate_per_minute"), (Integer) rs.getObject("batch_max_rows")), enterpriseId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }
}
