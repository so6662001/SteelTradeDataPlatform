package com.sdp.enterprise.ops.persistence.biz;

import com.sdp.enterprise.ops.IngestQuotaOverride;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 限流配额表（enterprise_ingest_quota）的存取。一家企业一行，读是主键点查。
 */
public final class JdbcIngestQuotaStore {

    /** 正式的表名。SQL 守卫按这个常量认下面语句里的表（字段 quota）。 */
    public static final String DEFAULT_QUOTA = "enterprise_ingest_quota";

    static final String COLUMNS = "enterprise_id, rate_per_minute, batch_max_rows, quota_version, updated_at";

    static final RowMapper<IngestQuotaOverride> MAPPER = (rs, rowNum) -> new IngestQuotaOverride(
            rs.getLong("enterprise_id"), rs.getObject("rate_per_minute", Integer.class),
            rs.getObject("batch_max_rows", Integer.class), rs.getLong("quota_version"),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String quota;

    public JdbcIngestQuotaStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, EnterpriseOpsTables.DEFAULT);
    }

    public JdbcIngestQuotaStore(JdbcTemplate bizJdbcTemplate, EnterpriseOpsTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.quota = tables.quota();
    }

    public Optional<IngestQuotaOverride> find(long enterpriseId) {
        return jdbc.query(findSql(), MAPPER, enterpriseId).stream().findFirst();
    }

    /** 第一次给这家企业定配额。已经有行了会抛 DuplicateKeyException。 */
    public void insert(IngestQuotaOverride first) {
        jdbc.update("INSERT INTO " + quota + " (" + COLUMNS + ", created_at) VALUES (?, ?, ?, ?, ?, ?)",
                first.enterpriseId(), first.ratePerMinute(), first.batchMaxRows(), first.quotaVersion(),
                first.updatedAt(), first.updatedAt());
    }

    /**
     * 带条件更新：库里的版本号还是 expectedVersion 才改。
     *
     * @return 改成了没有；false 是被别的操作先改了
     */
    public boolean update(IngestQuotaOverride next, long expectedVersion) {
        return jdbc.update("UPDATE " + quota + " SET rate_per_minute = ?, batch_max_rows = ?, quota_version = ?, "
                + "updated_at = ? WHERE enterprise_id = ? AND quota_version = ?", next.ratePerMinute(),
                next.batchMaxRows(), next.quotaVersion(), next.updatedAt(), next.enterpriseId(), expectedVersion) == 1;
    }

    /** 查询用的语句，给执行计划的自检用。 */
    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + quota + " WHERE enterprise_id = ?";
    }
}
