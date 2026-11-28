package com.sdp.detail.crypto.persistence.detail;

import com.sdp.common.crypto.EnterpriseDataKeyStore;
import com.sdp.common.crypto.MasterKeyPort.WrappedKey;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 企业数据密钥存在明细库的 enterprise_data_key 表里（已经用主密钥加密过）。只追加，不改不删。
 *
 * <p>只有 sdp-processor 的账号能写这张表（它负责加密写入）；sdp-aggregator、sdp-downstream-api 只读，用来解密。
 */
public class JdbcEnterpriseDataKeyStore implements EnterpriseDataKeyStore {

    /** 正式的表名。守卫测试扫描这个类里的 SQL 时，把 table 当成它来检查。 */
    private static final String DEFAULT_TABLE = "enterprise_data_key";
    private static final String COLUMNS = "enterprise_id, key_version, master_key_id, wrapped_key";

    private static final RowMapper<StoredDataKey> MAPPER = (rs, rowNum) -> new StoredDataKey(
            rs.getLong("enterprise_id"), rs.getInt("key_version"),
            new WrappedKey(rs.getString("master_key_id"), rs.getBytes("wrapped_key")));

    private final JdbcTemplate jdbcTemplate;
    private final String table;

    public JdbcEnterpriseDataKeyStore(JdbcTemplate detailJdbcTemplate) {
        this(detailJdbcTemplate, DEFAULT_TABLE);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    JdbcEnterpriseDataKeyStore(JdbcTemplate detailJdbcTemplate, String table) {
        if (!table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        this.jdbcTemplate = detailJdbcTemplate;
        this.table = table;
    }

    @Override
    public Optional<StoredDataKey> findLatest(long enterpriseId) {
        List<StoredDataKey> found = jdbcTemplate.query("SELECT " + COLUMNS + " FROM " + table + " "
                + "WHERE enterprise_id = ? ORDER BY key_version DESC LIMIT 1", MAPPER, enterpriseId);
        return found.stream().findFirst();
    }

    @Override
    public Optional<StoredDataKey> find(long enterpriseId, int keyVersion) {
        List<StoredDataKey> found = jdbcTemplate.query("SELECT " + COLUMNS + " FROM " + table + " "
                + "WHERE enterprise_id = ? AND key_version = ?", MAPPER, enterpriseId, keyVersion);
        return found.stream().findFirst();
    }

    @Override
    public boolean insertIfAbsent(StoredDataKey dataKey) {
        try {
            jdbcTemplate.update("INSERT INTO " + table + " (" + COLUMNS + ") VALUES (?, ?, ?, ?)",
                    dataKey.enterpriseId(), dataKey.keyVersion(), dataKey.wrappedKey().masterKeyId(),
                    dataKey.wrappedKey().wrapped());
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }
}
