package com.sdp.datagen.persistence.biz;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.datasource.BatchWriter;
import com.sdp.datagen.core.GenIds;
import com.sdp.datagen.core.GenStore;
import com.sdp.datagen.core.TableSpec;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 造数工具在业务库落库的那一半：写入走数据访问基座的 {@link BatchWriter}（主键冲突时跳过），
 * 数行数和清理是下面一张表一条的 SQL。
 *
 * <p>清理的范围：
 * <ul>
 *   <li>企业：标识在造数段里、而且统一社会信用代码以 XXGEN 开头的。两个条件都满足才删；</li>
 *   <li>板块状态、状态变更事件、购买主体、归并关系：属于造数企业的（企业标识在造数段里）。
 *       有人在页面上操作过造数企业多出来的行也在里面，企业删了它们没有留着的道理；</li>
 *   <li>标准仓库：标识在造数段里的；名称和别名：造数的，以及指向造数仓库的。</li>
 * </ul>
 * 种子企业（9,200,001 起）、自动化测试的企业（9,500,000 至 9,599,999）、真实的雪花标识都不在这些范围里。
 */
public final class JdbcBizGenStore implements GenStore {

    public static final String DEFAULT_ENTERPRISE = "enterprise";
    public static final String DEFAULT_STATUS = "enterprise_downstream_status";
    public static final String DEFAULT_EVENT = "enterprise_status_event";
    public static final String DEFAULT_BUYER = "buyer";
    public static final String DEFAULT_MEMBER = "buyer_member";
    public static final String DEFAULT_WAREHOUSE = "md_warehouse";
    public static final String DEFAULT_ALIAS = "md_warehouse_alias";

    private static final String CREDIT_CODE_PATTERN = GenIds.CREDIT_CODE_PREFIX + "%";

    private final JdbcTemplate jdbc;
    private final TransactionOperations transaction;
    private final int batchRows;
    private final String enterprise;
    private final String status;
    private final String event;
    private final String buyer;
    private final String member;
    private final String warehouse;
    private final String alias;
    private final Map<TableSpec, BatchWriter<Object[]>> writers = new ConcurrentHashMap<>();

    /**
     * @param bizJdbcTemplate 业务库的 JdbcTemplate，用业务后台服务的账号（这些表本来就是它负责写的）
     * @param batchRows       每条语句、每个事务最多多少行，不超过 1000
     */
    public JdbcBizGenStore(JdbcTemplate bizJdbcTemplate, TransactionOperations bizTransaction, BizGenTables tables,
            int batchRows) {
        if (batchRows < 1 || batchRows > BatchWriter.MAX_ROWS) {
            throw new IllegalArgumentException("每批的行数要在 1 到 " + BatchWriter.MAX_ROWS + " 之间");
        }
        this.jdbc = bizJdbcTemplate;
        this.transaction = bizTransaction;
        this.batchRows = batchRows;
        this.enterprise = tables.enterprise();
        this.status = tables.status();
        this.event = tables.event();
        this.buyer = tables.buyer();
        this.member = tables.member();
        this.warehouse = tables.warehouse();
        this.alias = tables.alias();
    }

    @Override
    public void insert(TableSpec table, List<Object[]> rows) {
        if (rows.size() > batchRows) {
            throw new IllegalArgumentException("一批最多写 " + batchRows + " 行，这次是 " + rows.size() + " 行");
        }
        writers.computeIfAbsent(table, spec -> BatchWriter.<Object[]>insertInto(actual(spec),
                spec.columns().toArray(new String[0])).ignoreDuplicates().rowsPerStatement(batchRows)
                .rowsPerTransaction(batchRows).build(jdbc, transaction, row -> row)).write(rows);
    }

    @Override
    public long countGenerated(TableSpec table) {
        Long count = switch (requireBiz(table).name()) {
            case DEFAULT_ENTERPRISE -> jdbc.queryForObject("SELECT COUNT(*) FROM " + enterprise
                    + " WHERE enterprise_id BETWEEN ? AND ? AND credit_code LIKE ?", Long.class,
                    GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX, CREDIT_CODE_PATTERN);
            case DEFAULT_STATUS -> jdbc.queryForObject("SELECT COUNT(*) FROM " + status
                    + " WHERE enterprise_id BETWEEN ? AND ?", Long.class, GenIds.ENTERPRISE_MIN,
                    GenIds.ENTERPRISE_MAX);
            case DEFAULT_EVENT -> jdbc.queryForObject("SELECT COUNT(*) FROM " + event
                    + " WHERE enterprise_id BETWEEN ? AND ? AND event_id BETWEEN ? AND ?", Long.class,
                    GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX, GenIds.eventIdMin(), GenIds.eventIdMax());
            case DEFAULT_BUYER -> jdbc.queryForObject("SELECT COUNT(*) FROM " + buyer
                    + " WHERE buyer_id BETWEEN ? AND ?", Long.class, GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX);
            case DEFAULT_MEMBER -> jdbc.queryForObject("SELECT COUNT(*) FROM " + member
                    + " WHERE member_id BETWEEN ? AND ?", Long.class, GenIds.memberIdMin(), GenIds.memberIdMax());
            case DEFAULT_WAREHOUSE -> jdbc.queryForObject("SELECT COUNT(*) FROM " + warehouse
                    + " WHERE warehouse_id BETWEEN ? AND ?", Long.class, GenIds.WAREHOUSE_MIN, GenIds.WAREHOUSE_MAX);
            case DEFAULT_ALIAS -> jdbc.queryForObject("SELECT COUNT(*) FROM " + alias
                    + " WHERE alias_id BETWEEN ? AND ?", Long.class, GenIds.aliasIdMin(), GenIds.aliasIdMax());
            default -> throw unknown(table);
        };
        return count == null ? 0 : count;
    }

    @Override
    public int deleteGenerated(TableSpec table, int limit) {
        if (limit < 1 || limit > BatchWriter.MAX_ROWS) {
            throw new IllegalArgumentException("一次删的行数要在 1 到 " + BatchWriter.MAX_ROWS + " 之间");
        }
        String name = requireBiz(table).name();
        Integer deleted = transaction.execute(tx -> switch (name) {
            case DEFAULT_ENTERPRISE -> jdbc.update("DELETE FROM " + enterprise
                    + " WHERE enterprise_id BETWEEN ? AND ? AND credit_code LIKE ? LIMIT ?",
                    GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX, CREDIT_CODE_PATTERN, limit);
            case DEFAULT_STATUS -> jdbc.update("DELETE FROM " + status
                    + " WHERE enterprise_id BETWEEN ? AND ? LIMIT ?", GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX,
                    limit);
            case DEFAULT_EVENT -> jdbc.update("DELETE FROM " + event
                    + " WHERE enterprise_id BETWEEN ? AND ? LIMIT ?", GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX,
                    limit);
            case DEFAULT_BUYER -> jdbc.update("DELETE FROM " + buyer
                    + " WHERE buyer_id BETWEEN ? AND ? OR principal_enterprise_id BETWEEN ? AND ? LIMIT ?",
                    GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX, GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX,
                    limit);
            case DEFAULT_MEMBER -> jdbc.update("DELETE FROM " + member
                    + " WHERE member_id BETWEEN ? AND ? OR enterprise_id BETWEEN ? AND ? OR buyer_id BETWEEN ? AND ?"
                    + " LIMIT ?", GenIds.memberIdMin(), GenIds.memberIdMax(), GenIds.ENTERPRISE_MIN,
                    GenIds.ENTERPRISE_MAX, GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX, limit);
            case DEFAULT_WAREHOUSE -> jdbc.update("DELETE FROM " + warehouse
                    + " WHERE warehouse_id BETWEEN ? AND ? LIMIT ?", GenIds.WAREHOUSE_MIN, GenIds.WAREHOUSE_MAX,
                    limit);
            case DEFAULT_ALIAS -> jdbc.update("DELETE FROM " + alias
                    + " WHERE alias_id BETWEEN ? AND ? OR warehouse_id BETWEEN ? AND ? LIMIT ?",
                    GenIds.aliasIdMin(), GenIds.aliasIdMax(), GenIds.WAREHOUSE_MIN, GenIds.WAREHOUSE_MAX, limit);
            default -> throw unknown(table);
        });
        return deleted == null ? 0 : deleted;
    }

    /** 正式的表名换成实际要写的表名（集成测试里是临时表）。 */
    private String actual(TableSpec table) {
        return switch (requireBiz(table).name()) {
            case DEFAULT_ENTERPRISE -> enterprise;
            case DEFAULT_STATUS -> status;
            case DEFAULT_EVENT -> event;
            case DEFAULT_BUYER -> buyer;
            case DEFAULT_MEMBER -> member;
            case DEFAULT_WAREHOUSE -> warehouse;
            case DEFAULT_ALIAS -> alias;
            default -> throw unknown(table);
        };
    }

    private static TableSpec requireBiz(TableSpec table) {
        if (table.database() != SdpDatabase.BIZ) {
            throw new IllegalArgumentException(table.qualifiedName() + " 不在业务库里");
        }
        return table;
    }

    private static IllegalArgumentException unknown(TableSpec table) {
        return new IllegalArgumentException("造数工具不认识 " + table.qualifiedName()
                + "：新加的表要在 JdbcBizGenStore 里补上数行数和清理的 SQL");
    }
}
