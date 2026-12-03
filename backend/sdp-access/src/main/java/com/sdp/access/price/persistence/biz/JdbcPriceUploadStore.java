package com.sdp.access.price.persistence.biz;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.access.price.PriceDefaults;
import com.sdp.access.price.PriceScope;
import com.sdp.access.price.PriceUploadChange;
import com.sdp.access.price.PriceUploadSetting;
import com.sdp.access.price.PriceUploadStatus;
import com.sdp.common.paging.KeysetSpec;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 价格上传设置表 price_upload_setting 和变更记录表 price_upload_change_log 的存取。
 *
 * <p>设置表一家企业一行，按企业标识的主键点查；没有行就是关闭。改设置是带条件的更新（比着版本号和原状态），
 * 两个人同时改只有一个改得动。变更记录只有插入和查询。企业标识由调用方从登录态取，
 * 或者由网关从已经验过签的应用上取，不从请求里取。
 */
public final class JdbcPriceUploadStore {

    public static final String DEFAULT_SETTING = "price_upload_setting";
    public static final String DEFAULT_CHANGELOG = "price_upload_change_log";

    /** 变更记录翻页的顺序：新的在前（标识是雪花，后保存的大）。 */
    public static final KeysetSpec CHANGE_ORDER = KeysetSpec.descending("change_id");

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
    };

    private static final String SETTING_COLUMNS = "enterprise_id, status, scope_categories, scope_products, "
            + "scope_mills, scope_warehouses, default_tax_included, default_price_term, default_weight_mode, "
            + "terms_confirmed_at, opened_at, opened_by, opened_by_name, closed_at, setting_version, created_at, "
            + "updated_at";

    private static final String CHANGE_COLUMNS = "change_id, enterprise_id, change_type, summary, detail, "
            + "changed_by, changed_by_name, created_at";

    private static final RowMapper<PriceUploadSetting> SETTING_MAPPER = (rs, rowNum) -> new PriceUploadSetting(
            rs.getLong("enterprise_id"), PriceUploadStatus.valueOf(rs.getString("status")),
            new PriceScope(strings(rs.getString("scope_categories")), strings(rs.getString("scope_products")),
                    strings(rs.getString("scope_mills")), strings(rs.getString("scope_warehouses"))),
            new PriceDefaults(rs.getInt("default_tax_included") == 1,
                    PriceDefaults.Term.valueOf(rs.getString("default_price_term")),
                    PriceDefaults.WeightMode.valueOf(rs.getString("default_weight_mode"))),
            rs.getObject("terms_confirmed_at", LocalDateTime.class), rs.getObject("opened_at", LocalDateTime.class),
            rs.getObject("opened_by", Long.class), rs.getString("opened_by_name"),
            rs.getObject("closed_at", LocalDateTime.class), rs.getLong("setting_version"),
            rs.getObject("created_at", LocalDateTime.class), rs.getObject("updated_at", LocalDateTime.class));

    private static final RowMapper<PriceUploadChange> CHANGE_MAPPER = (rs, rowNum) -> new PriceUploadChange(
            rs.getLong("change_id"), rs.getLong("enterprise_id"),
            PriceUploadChange.Type.valueOf(rs.getString("change_type")), rs.getString("summary"),
            rs.getString("detail"), rs.getLong("changed_by"), rs.getString("changed_by_name"),
            rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String findSql;
    private final String insertSql;
    private final String updateSql;
    private final String insertChangeSql;
    private final String changePageSql;
    private final String changePageAfterSql;

    public JdbcPriceUploadStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_SETTING, DEFAULT_CHANGELOG);
    }

    /**
     * @param setting   设置表的表名。正式运行是 {@link #DEFAULT_SETTING}；能换只是为了集成测试用临时表（it_prc_ 开头）
     * @param changelog 变更记录表的表名，同上
     */
    public JdbcPriceUploadStore(JdbcTemplate bizJdbcTemplate, String setting, String changelog) {
        requireName(setting);
        requireName(changelog);
        this.jdbcTemplate = bizJdbcTemplate;
        this.findSql = "SELECT " + SETTING_COLUMNS + " FROM " + setting + " WHERE enterprise_id = ?";
        this.insertSql = "INSERT INTO " + setting + " (" + SETTING_COLUMNS
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.updateSql = "UPDATE " + setting + " SET status = ?, scope_categories = ?, scope_products = ?, "
                + "scope_mills = ?, scope_warehouses = ?, default_tax_included = ?, default_price_term = ?, "
                + "default_weight_mode = ?, terms_confirmed_at = ?, opened_at = ?, opened_by = ?, opened_by_name = ?, "
                + "closed_at = ?, setting_version = setting_version + 1, updated_at = ? "
                + "WHERE enterprise_id = ? AND setting_version = ? AND status = ?";
        this.insertChangeSql = "INSERT INTO " + changelog + " (" + CHANGE_COLUMNS
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        // 一家企业的行在表里占得多的时候优化器按代价算宁可扫全表，所以指明用哪个索引
        String pageHead = "SELECT /*+ USE_INDEX(" + changelog + ", idx_price_upload_change_log_ent) */ "
                + CHANGE_COLUMNS + " FROM " + changelog + " WHERE enterprise_id = ?";
        String pageTail = " ORDER BY " + CHANGE_ORDER.orderBy() + " LIMIT ?";
        this.changePageSql = pageHead + pageTail;
        this.changePageAfterSql = pageHead + " AND " + CHANGE_ORDER.predicate() + pageTail;
    }

    static void requireName(String table) {
        if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
    }

    /** 这家企业的设置；没有设置过（没有行）为空。 */
    public Optional<PriceUploadSetting> find(long enterpriseId) {
        return jdbcTemplate.query(findSql, SETTING_MAPPER, enterpriseId).stream().findFirst();
    }

    /** 第一次开启时插入。这家企业已经有行（别人刚开启过），抛 DuplicateKeyException。版本号由调用方给 1。 */
    public void insert(PriceUploadSetting setting) {
        PriceScope scope = setting.scope();
        PriceDefaults defaults = setting.defaults();
        jdbcTemplate.update(insertSql, setting.enterpriseId(), setting.status().name(), json(scope.categories()),
                json(scope.products()), json(scope.mills()), json(scope.warehouses()),
                defaults.taxIncluded() ? 1 : 0, defaults.term().name(), defaults.weightMode().name(),
                setting.termsConfirmedAt(), setting.openedAt(), setting.openedBy(), setting.openedByName(),
                setting.closedAt(), setting.version(), setting.createdAt(), setting.updatedAt());
    }

    /**
     * 把这家企业的设置改成 changed 的样子，版本号加 1。只有库里现在的版本号和状态还是读到时的才改。
     *
     * @param changed         改完以后的内容（它的 version、createdAt 不看）
     * @param expectedVersion 读到时的版本号
     * @param expectedStatus  读到时的状态
     * @return 改到了没有；没改到是被别的操作抢先了
     */
    public boolean update(PriceUploadSetting changed, long expectedVersion, PriceUploadStatus expectedStatus) {
        PriceScope scope = changed.scope();
        PriceDefaults defaults = changed.defaults();
        return jdbcTemplate.update(updateSql, changed.status().name(), json(scope.categories()),
                json(scope.products()), json(scope.mills()), json(scope.warehouses()),
                defaults.taxIncluded() ? 1 : 0, defaults.term().name(), defaults.weightMode().name(),
                changed.termsConfirmedAt(), changed.openedAt(), changed.openedBy(), changed.openedByName(),
                changed.closedAt(), changed.updatedAt(), changed.enterpriseId(), expectedVersion,
                expectedStatus.name()) == 1;
    }

    public void insertChange(PriceUploadChange change) {
        jdbcTemplate.update(insertChangeSql, change.changeId(), change.enterpriseId(), change.type().name(),
                change.summary(), change.detail(), change.changedBy(), change.changedByName(), change.createdAt());
    }

    /**
     * 一家企业的变更记录，新的在前。
     *
     * @param afterChangeId 上一页最后一条的标识；第一页为 null
     * @param fetchSize     取多少行（一页的大小加 1）
     */
    public List<PriceUploadChange> changes(long enterpriseId, Long afterChangeId, int fetchSize) {
        return afterChangeId == null
                ? jdbcTemplate.query(changePageSql, CHANGE_MAPPER, enterpriseId, fetchSize)
                : jdbcTemplate.query(changePageAfterSql, CHANGE_MAPPER, enterpriseId, afterChangeId, fetchSize);
    }

    /** 清单写成表里存的 JSON 字符串数组。 */
    public static String json(List<String> values) {
        try {
            return JSON.writeValueAsString(values);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("范围写不成 JSON", e);
        }
    }

    private static List<String> strings(String json) {
        try {
            return JSON.readValue(json, STRINGS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("表里的范围读不出来", e);
        }
    }

    /** 这个类用到的全部语句（名字 → SQL），给执行计划自检用。 */
    Map<String, String> statements() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("find", findSql);
        all.put("insert", insertSql);
        all.put("update", updateSql);
        all.put("insertChange", insertChangeSql);
        all.put("changePage", changePageSql);
        all.put("changePageAfter", changePageAfterSql);
        return all;
    }
}
