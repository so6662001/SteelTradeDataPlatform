package com.sdp.params.persistence.biz;

import com.sdp.common.params.EffectiveContent;
import com.sdp.params.ParamEffectiveStore;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * “此刻生效的内容”，一个对象一行，主键是（变更类型，对象键）。
 *
 * <p>两张结构相同的表：平台参数在 param_effective（网关、数据处理、上游、下游四个应用的账号有读的权限），
 * 规则型变更在 param_rule_effective（只有业务后台和聚合服务读得到）。分开是为了让表级授权授得窄：
 * 奖励规则、商品价格这些内容不该让只需要读平台参数的应用读到。
 */
public final class JdbcParamEffectiveStore implements ParamEffectiveStore {

    public static final String DEFAULT_TABLE = "param_effective";
    /** 规则型变更生效的内容。 */
    public static final String RULE_TABLE = "param_rule_effective";

    private static final RowMapper<EffectiveContent> MAPPER = (rs, rowNum) -> new EffectiveContent(
            rs.getString("param_type"), rs.getString("object_key"), rs.getInt("version_no"),
            rs.getString("param_value"), rs.getObject("effective_from", LocalDateTime.class),
            rs.getLong("change_id"));

    private final JdbcTemplate jdbcTemplate;
    private final String findSql;
    private final String findAllSql;
    private final String putSql;

    /** 平台参数的那一张。 */
    public JdbcParamEffectiveStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    /** 规则型变更的那一张。 */
    public static JdbcParamEffectiveStore forRules(JdbcTemplate bizJdbcTemplate) {
        return new JdbcParamEffectiveStore(bizJdbcTemplate, RULE_TABLE);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    JdbcParamEffectiveStore(JdbcTemplate bizJdbcTemplate, String table) {
        if (!table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        this.jdbcTemplate = bizJdbcTemplate;
        this.findSql = "SELECT param_type, object_key, version_no, param_value, effective_from, change_id FROM "
                + table + " WHERE param_type = ? AND object_key = ?";
        this.findAllSql = "SELECT param_type, object_key, version_no, param_value, effective_from, change_id FROM "
                + table + " WHERE param_type = ? ORDER BY object_key LIMIT 5000";
        this.putSql = "INSERT INTO " + table + " (param_type, object_key, version_no, param_value, effective_from, "
                + "change_id, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE "
                + "version_no = VALUES(version_no), param_value = VALUES(param_value), "
                + "effective_from = VALUES(effective_from), change_id = VALUES(change_id), "
                + "updated_at = VALUES(updated_at)";
    }

    @Override
    public Optional<EffectiveContent> find(String paramType, String objectKey) {
        return jdbcTemplate.query(findSql, MAPPER, paramType, objectKey).stream().findFirst();
    }

    @Override
    public List<EffectiveContent> findAll(String paramType) {
        return jdbcTemplate.query(findAllSql, MAPPER, paramType);
    }

    @Override
    public void put(EffectiveContent content, LocalDateTime now) {
        jdbcTemplate.update(putSql, content.paramType(), content.objectKey(), content.versionNo(), content.value(),
                content.effectiveFrom(), content.changeId(), now);
    }

    /** 给执行计划的自检用。 */
    String findSql() {
        return findSql;
    }

    String findAllSql() {
        return findAllSql;
    }
}
