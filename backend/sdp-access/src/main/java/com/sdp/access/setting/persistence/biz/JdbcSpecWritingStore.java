package com.sdp.access.setting.persistence.biz;

import com.sdp.access.AccessEnv;
import com.sdp.access.setting.SpecWriting;
import com.sdp.access.setting.SpecWritingDeclaration;
import com.sdp.common.paging.KeysetSpec;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 规格写法声明表 spec_writing_declaration 的存取。
 *
 * <p>只有插入和查询：一次变更一行，旧行不改、不删（下游业务服务的账号对这张表也只有查询和插入的权限）。
 * 同一家企业、同一个环境、同一个品名的 change_seq 唯一：两个人同时改，后到的插入抛 DuplicateKeyException。
 * 企业标识由调用方从登录态取，或者由处理数据的一方从已经验过签的应用上取，不从请求里取。
 */
public final class JdbcSpecWritingStore {

    public static final String DEFAULT_TABLE = "spec_writing_declaration";

    /** 变更记录翻页的顺序：新的在前（标识是雪花，后保存的大）。 */
    public static final KeysetSpec ORDER = KeysetSpec.descending("declaration_id");

    private static final String COLUMNS = "declaration_id, enterprise_id, env, product_id, change_seq, from_writing, "
            + "to_writing, effective_at, changed_by, changed_by_name, created_at";

    private static final RowMapper<SpecWritingDeclaration> MAPPER = (rs, rowNum) -> new SpecWritingDeclaration(
            rs.getLong("declaration_id"), rs.getLong("enterprise_id"), AccessEnv.valueOf(rs.getString("env")),
            rs.getLong("product_id"), rs.getInt("change_seq"), SpecWriting.valueOf(rs.getString("from_writing")),
            SpecWriting.valueOf(rs.getString("to_writing")), rs.getObject("effective_at", LocalDateTime.class),
            rs.getLong("changed_by"), rs.getString("changed_by_name"),
            rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String latestSql;
    private final String atSql;
    private final String pageSql;
    private final String pageAfterSql;
    private final String pageOfEnvSql;
    private final String pageOfEnvAfterSql;

    public JdbcSpecWritingStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    /**
     * @param table 表名。正式运行是 {@link #DEFAULT_TABLE}；能换只是为了集成测试用临时表（it_ups_ 开头）
     */
    public JdbcSpecWritingStore(JdbcTemplate bizJdbcTemplate, String table) {
        if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertSql = "INSERT INTO " + table + " (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        // 一家企业的行在表里占得多的时候优化器按代价算宁可扫全表，所以每条查询都指明用哪个索引
        String byProduct = " FROM " + table + " WHERE enterprise_id = ? AND env = ? AND product_id = ?";
        this.latestSql = "SELECT /*+ USE_INDEX(" + table + ", uk_spec_writing_declaration_seq) */ " + COLUMNS
                + byProduct + " ORDER BY change_seq DESC LIMIT 1";
        // 同一个品名的生效时间一次比一次晚，按生效时间倒着找到的第一条就是那一刻生效的；索引上只读这一条
        this.atSql = "SELECT /*+ USE_INDEX(" + table + ", idx_spec_writing_declaration_at) */ " + COLUMNS
                + byProduct + " AND effective_at <= ? ORDER BY effective_at DESC LIMIT 1";
        String pageHead = "SELECT /*+ USE_INDEX(" + table + ", idx_spec_writing_declaration_log) */ " + COLUMNS
                + " FROM " + table + " WHERE enterprise_id = ?";
        String pageOfEnvHead = "SELECT /*+ USE_INDEX(" + table + ", idx_spec_writing_declaration_env_log) */ "
                + COLUMNS + " FROM " + table + " WHERE enterprise_id = ? AND env = ?";
        String pageTail = " ORDER BY " + ORDER.orderBy() + " LIMIT ?";
        this.pageSql = pageHead + pageTail;
        this.pageAfterSql = pageHead + " AND " + ORDER.predicate() + pageTail;
        this.pageOfEnvSql = pageOfEnvHead + pageTail;
        this.pageOfEnvAfterSql = pageOfEnvHead + " AND " + ORDER.predicate() + pageTail;
    }

    /**
     * 插入一次变更。这个品名的这个序号已经有了（别人刚改过），抛 DuplicateKeyException。
     */
    public void insert(SpecWritingDeclaration change) {
        jdbcTemplate.update(insertSql, change.declarationId(), change.enterpriseId(), change.env().name(),
                change.productId(), change.changeSeq(), change.fromWriting().name(), change.toWriting().name(),
                change.effectiveAt(), change.changedBy(), change.changedByName(), change.createdAt());
    }

    /** 这家企业这个环境这个品名最近的一次变更，也就是现在的声明；没有声明过为空。 */
    public Optional<SpecWritingDeclaration> latest(long enterpriseId, AccessEnv env, long productId) {
        return jdbcTemplate.query(latestSql, MAPPER, enterpriseId, env.name(), productId).stream().findFirst();
    }

    /** 这家企业这个环境这个品名在某一刻生效的那次变更（生效时间不晚于那一刻的最后一次）；那一刻还没有声明过为空。 */
    public Optional<SpecWritingDeclaration> at(long enterpriseId, AccessEnv env, long productId,
            LocalDateTime moment) {
        return jdbcTemplate.query(atSql, MAPPER, enterpriseId, env.name(), productId, moment).stream().findFirst();
    }

    /**
     * 一家企业的变更记录，新的在前。
     *
     * @param env                只看这个环境的；不限为 null
     * @param afterDeclarationId 上一页最后一条的标识；第一页为 null
     * @param fetchSize          取多少行（一页的大小加 1）
     */
    public List<SpecWritingDeclaration> page(long enterpriseId, AccessEnv env, Long afterDeclarationId,
            int fetchSize) {
        List<Object> args = new ArrayList<>();
        args.add(enterpriseId);
        if (env != null) {
            args.add(env.name());
        }
        if (afterDeclarationId != null) {
            args.add(afterDeclarationId);
        }
        args.add(fetchSize);
        String sql;
        if (env == null) {
            sql = afterDeclarationId == null ? pageSql : pageAfterSql;
        } else {
            sql = afterDeclarationId == null ? pageOfEnvSql : pageOfEnvAfterSql;
        }
        return jdbcTemplate.query(sql, MAPPER, args.toArray());
    }

    /** 这个类用到的全部语句（名字 → SQL），给执行计划自检用。 */
    Map<String, String> statements() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("insert", insertSql);
        all.put("latest", latestSql);
        all.put("at", atSql);
        all.put("page", pageSql);
        all.put("pageAfter", pageAfterSql);
        all.put("pageOfEnv", pageOfEnvSql);
        all.put("pageOfEnvAfter", pageOfEnvAfterSql);
        return all;
    }
}
