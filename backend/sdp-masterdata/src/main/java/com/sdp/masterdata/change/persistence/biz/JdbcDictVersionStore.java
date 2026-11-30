package com.sdp.masterdata.change.persistence.biz;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.change.DictVersion;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 字典版本号（业务库的 md_dict_version、md_dict_version_log）。
 */
public final class JdbcDictVersionStore {

    public static final String DEFAULT_VERSION = "md_dict_version";
    public static final String DEFAULT_LOG = "md_dict_version_log";

    private static final String COLUMNS = "dict_type, version_seq, version_label, change_ref, changed_at";

    private static final RowMapper<DictVersion> MAPPER = (rs, rowNum) -> new DictVersion(
            DictType.ofCode(rs.getString("dict_type")).orElseThrow(), rs.getLong("version_seq"),
            rs.getString("version_label"), rs.getString("change_ref"),
            rs.getObject("changed_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String version;
    private final String log;

    public JdbcDictVersionStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_VERSION, DEFAULT_LOG);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    public JdbcDictVersionStore(JdbcTemplate bizJdbcTemplate, String version, String log) {
        this.jdbc = bizJdbcTemplate;
        this.version = ChangeTables.checked(version);
        this.log = ChangeTables.checked(log);
    }

    public Optional<DictVersion> find(DictType type) {
        return jdbc.query(findSql(), MAPPER, type.code()).stream().findFirst();
    }

    /** 锁住这一行再读：同一种字典的两次变更排队。要在事务里。 */
    public Optional<DictVersion> lock(DictType type) {
        return jdbc.query(findSql() + " FOR UPDATE", MAPPER, type.code()).stream().findFirst();
    }

    /** 九种字典现行的版本：按主键一次取九行。 */
    public List<DictVersion> all() {
        Object[] codes = Arrays.stream(DictType.values()).map(DictType::code).toArray();
        return jdbc.query(allSql(codes.length), MAPPER, codes);
    }

    /** 现行版本换成下一版，同时记进版本记录。要在事务里，而且先 {@link #lock} 过。 */
    public void advance(DictVersion current, DictVersion next) {
        int updated = jdbc.update("UPDATE " + version + " SET version_seq = ?, version_label = ?, change_ref = ?, "
                + "changed_at = ? WHERE dict_type = ? AND version_seq = ?", next.seq(), next.label(),
                ChangeTables.limit(next.changeRef(), 64), next.changedAt(), next.type().code(), current.seq());
        if (updated != 1) {
            throw new IllegalStateException("字典 " + next.type().code() + " 的版本号被别的事务改过");
        }
        jdbc.update("INSERT INTO " + log + " (dict_type, version_seq, version_label, change_ref, changed_at) "
                + "VALUES (?, ?, ?, ?, ?)", next.type().code(), next.seq(), next.label(),
                ChangeTables.limit(next.changeRef(), 64), next.changedAt());
    }

    /** 从新到旧。 */
    public List<DictVersion> history(DictType type, int limit) {
        return jdbc.query(historySql(limit), MAPPER, type.code());
    }

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + version + " WHERE dict_type = ?";
    }

    String allSql(int count) {
        return "SELECT " + COLUMNS + " FROM " + version + " WHERE dict_type IN (" + "?, ".repeat(count - 1) + "?)";
    }

    String historySql(int limit) {
        return "SELECT " + COLUMNS + " FROM " + log + " WHERE dict_type = ? AND version_seq > 0 "
                + "ORDER BY dict_type DESC, version_seq DESC LIMIT " + limit;
    }
}
