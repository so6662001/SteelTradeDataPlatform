package com.sdp.enterprise.qualification.persistence.biz;

import com.sdp.enterprise.qualification.MaterialItem;
import com.sdp.enterprise.qualification.MaterialRequirement;
import com.sdp.enterprise.qualification.MaterialScope;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 证明材料清单配置的读写。只有十几行：取全部按主键范围读，单项按主键点查；修改带行版本号。
 */
public final class JdbcMaterialItemStore {

    public static final String DEFAULT_ITEM = "qualification_material_item";

    /** 清单最多多少项。取全部时按这个数封顶，新增时超过就拒绝。 */
    public static final int MAX_ITEMS = 200;

    static final String COLUMNS = "item_id, scope, name, check_point, requirement, group_name, enabled, sort_no, "
            + "row_version";

    static final RowMapper<MaterialItem> MAPPER = (rs, rowNum) -> new MaterialItem(rs.getLong("item_id"),
            MaterialScope.valueOf(rs.getString("scope")), rs.getString("name"), rs.getString("check_point"),
            MaterialRequirement.valueOf(rs.getString("requirement")), rs.getString("group_name"),
            rs.getInt("enabled") == 1, rs.getInt("sort_no"), rs.getInt("row_version"));

    private final JdbcTemplate jdbc;
    private final String item;

    public JdbcMaterialItemStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, QualificationTables.DEFAULT);
    }

    public JdbcMaterialItemStore(JdbcTemplate bizJdbcTemplate, QualificationTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.item = tables.item();
    }

    /** 清单的全部项（停用的也在），按显示顺序。 */
    public List<MaterialItem> all() {
        return jdbc.query(allSql(), MAPPER, MAX_ITEMS).stream()
                .sorted((a, b) -> a.sortNo() != b.sortNo() ? Integer.compare(a.sortNo(), b.sortNo())
                        : Long.compare(a.itemId(), b.itemId()))
                .toList();
    }

    public Optional<MaterialItem> find(long itemId) {
        return jdbc.query(findSql(), MAPPER, itemId).stream().findFirst();
    }

    public void insert(MaterialItem row, long updatedBy, LocalDateTime now) {
        jdbc.update("INSERT INTO " + item + " (" + COLUMNS + ", updated_by, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                row.itemId(), row.scope().name(), row.name(), row.checkPoint(), row.requirement().name(),
                row.groupName(), row.enabled() ? 1 : 0, row.sortNo(), row.rowVersion(), updatedBy, now, now);
    }

    /**
     * 改一项：库里还是 expectedVersion 那个行版本号才改，版本号加 1。
     *
     * @return 改到了没有
     */
    public boolean update(MaterialItem next, int expectedVersion, long updatedBy, LocalDateTime now) {
        return jdbc.update("UPDATE " + item + " SET scope = ?, name = ?, check_point = ?, requirement = ?, "
                + "group_name = ?, enabled = ?, sort_no = ?, row_version = row_version + 1, updated_by = ?, "
                + "updated_at = ? WHERE item_id = ? AND row_version = ?",
                next.scope().name(), next.name(), next.checkPoint(), next.requirement().name(), next.groupName(),
                next.enabled() ? 1 : 0, next.sortNo(), updatedBy, now, next.itemId(), expectedVersion) == 1;
    }

    String allSql() {
        return "SELECT " + COLUMNS + " FROM " + item + " WHERE item_id > 0 ORDER BY item_id LIMIT ?";
    }

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + item + " WHERE item_id = ?";
    }
}
