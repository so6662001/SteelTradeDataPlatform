package com.sdp.params.disclosure.persistence.biz;

import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.disclosure.DisclosureGranularityStore;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 分品类披露粒度的两张表（业务库的 disclosure_granularity、disclosure_granularity_version）。
 *
 * <p>都是小表：现行表一个大类一行（现在 9 行），整张读是主键上的范围扫描；版本表按主键前缀（大类编码）读一个大类的全部版本，
 * 按（大类编码，版本号）点查一个版本。执行计划见 backend/README.md“披露参数与分品类披露粒度”。
 *
 * <p>whole_period 为空是这个大类没有单独设整周期（V280、V281 把这一列改成可空）；sub_product_region 新写的都是 NATIONAL，
 * 以前的版本里有 PROVINCE、CITY，照样读得出来。
 */
public final class JdbcDisclosureGranularityStore implements DisclosureGranularityStore {

    /*
     * 正式的表名。下面的表名字段（current、version）因为测试要换成临时表才做成了字段；
     * 大表 SQL 纪律的守卫检查按“DEFAULT_ 加字段名的大写”找到这里的常量，照正式的表名来看每一条语句。
     */
    public static final String DEFAULT_CURRENT = "disclosure_granularity";
    public static final String DEFAULT_VERSION = "disclosure_granularity_version";

    /** 一次最多读多少个大类。大类是个位数到几十个，到不了这个数；到了就按读不到处理，不悄悄少读。 */
    static final int MAX_CATEGORIES = 1000;
    /** 一个大类最多读多少个版本。一个大类一年改不了几次。 */
    static final int MAX_VERSIONS = 500;

    private static final String COLUMNS = "category_code, finest_region, finest_time, spec_level, "
            + "sub_product_region, whole_period, version_no, effective_from, change_id";

    private static final RowMapper<CategoryDisclosureGranularity> MAPPER = (rs, rowNum) -> {
        long changeId = rs.getLong("change_id");
        Long change = rs.wasNull() ? null : changeId;
        return new CategoryDisclosureGranularity(rs.getString("category_code"),
                new DisclosureGranularity(DisclosureRegionGrain.valueOf(rs.getString("finest_region")),
                        DisclosureTimeGrain.valueOf(rs.getString("finest_time")),
                        DisclosureSpecLevel.valueOf(rs.getString("spec_level")),
                        DisclosureSubProductRegion.valueOf(rs.getString("sub_product_region")),
                        wholePeriod(rs.getString("whole_period"))),
                rs.getInt("version_no"), rs.getObject("effective_from", LocalDateTime.class), change);
    };

    /** 空的是没有单独设整周期。 */
    private static DisclosureWholePeriod wholePeriod(String stored) {
        return stored == null ? null : DisclosureWholePeriod.valueOf(stored);
    }

    private static String name(DisclosureWholePeriod wholePeriod) {
        return wholePeriod == null ? null : wholePeriod.name();
    }

    private final JdbcTemplate jdbc;
    private final String current;
    private final String version;

    public JdbcDisclosureGranularityStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_CURRENT, DEFAULT_VERSION);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    JdbcDisclosureGranularityStore(JdbcTemplate bizJdbcTemplate, String current, String version) {
        this.jdbc = bizJdbcTemplate;
        this.current = checked(current);
        this.version = checked(version);
    }

    @Override
    public List<CategoryDisclosureGranularity> findAll() {
        List<CategoryDisclosureGranularity> rows = jdbc.query(findAllSql(), MAPPER);
        if (rows.size() > MAX_CATEGORIES) {
            throw new IllegalStateException("披露粒度的现行配置超过了 " + MAX_CATEGORIES + " 行，读不全");
        }
        return rows;
    }

    @Override
    public List<CategoryDisclosureGranularity> versions(String categoryCode) {
        return jdbc.query(versionsSql(), MAPPER, categoryCode);
    }

    @Override
    public Optional<CategoryDisclosureGranularity> version(String categoryCode, int versionNo) {
        return jdbc.query(versionSql(), MAPPER, categoryCode, versionNo).stream().findFirst();
    }

    @Override
    public void record(CategoryDisclosureGranularity row, LocalDateTime now) {
        DisclosureGranularity value = row.granularity();
        jdbc.update(insertVersionSql(), row.categoryCode(), row.versionNo(), value.finestRegion().name(),
                value.finestTime().name(), value.specLevel().name(), value.subProductRegion().name(),
                name(value.wholePeriod()), row.effectiveFrom(), row.changeId(), now);
        jdbc.update(putCurrentSql(), row.categoryCode(), value.finestRegion().name(), value.finestTime().name(),
                value.specLevel().name(), value.subProductRegion().name(), name(value.wholePeriod()),
                row.versionNo(), row.effectiveFrom(), row.changeId(), now);
    }

    // 下面几条语句给执行计划的自检用，所以不是私有的

    /** 整张读：主键上的范围扫描，多读一行用来发现“超过上限”。 */
    String findAllSql() {
        return "SELECT " + COLUMNS + " FROM " + current + " WHERE category_code >= '' ORDER BY category_code LIMIT "
                + (MAX_CATEGORIES + 1);
    }

    String versionsSql() {
        return "SELECT " + COLUMNS + " FROM " + version
                + " WHERE category_code = ? ORDER BY version_no DESC LIMIT " + MAX_VERSIONS;
    }

    String versionSql() {
        return "SELECT " + COLUMNS + " FROM " + version + " WHERE category_code = ? AND version_no = ?";
    }

    /** 版本表只增不改：同一个版本写第二次会撞主键，整条生效回滚，不会悄悄盖掉已有的版本。 */
    String insertVersionSql() {
        return "INSERT INTO " + version + " (category_code, version_no, finest_region, finest_time, spec_level, "
                + "sub_product_region, whole_period, effective_from, change_id, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
    }

    String putCurrentSql() {
        return "INSERT INTO " + current + " (category_code, finest_region, finest_time, spec_level, "
                + "sub_product_region, whole_period, version_no, effective_from, change_id, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE "
                + "finest_region = VALUES(finest_region), finest_time = VALUES(finest_time), "
                + "spec_level = VALUES(spec_level), sub_product_region = VALUES(sub_product_region), "
                + "whole_period = VALUES(whole_period), version_no = VALUES(version_no), "
                + "effective_from = VALUES(effective_from), change_id = VALUES(change_id), "
                + "updated_at = VALUES(updated_at)";
    }

    private static String checked(String table) {
        if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        return table;
    }
}
