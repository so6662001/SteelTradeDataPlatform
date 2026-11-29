package com.sdp.masterdata.region.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.RegionSyncBatch;
import com.sdp.masterdata.region.RegionSyncChange;
import com.sdp.masterdata.region.RegionSyncChangeType;
import com.sdp.masterdata.region.RegionSyncOrigin;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 行政区划的同步批次和每批的逐条变化（业务库的 md_region_sync、md_region_sync_item）。
 */
public final class JdbcRegionSyncStore {

    public static final String DEFAULT_SYNC = "md_region_sync";
    public static final String DEFAULT_ITEM = "md_region_sync_item";

    private static final String BATCH_COLUMNS = "sync_id, sync_seq, version, origin, source_note, added_count, "
            + "renamed_count, moved_count, disabled_count, reenabled_count, operator_name, applied_at";
    private static final String ITEM_COLUMNS = "region_code, change_type, level, old_name, new_name, "
            + "old_parent_code, new_parent_code, successor_code";

    private static final KeysetSpec BATCH_ORDER = KeysetSpec.descending("sync_seq");
    private static final KeysetSpec ITEM_ORDER = KeysetSpec.ascending("region_code", "change_type");

    private static final RowMapper<RegionSyncBatch> BATCH_MAPPER = (rs, rowNum) -> new RegionSyncBatch(
            rs.getLong("sync_id"), rs.getInt("sync_seq"), rs.getString("version"),
            RegionSyncOrigin.valueOf(rs.getString("origin")), rs.getString("source_note"),
            rs.getInt("added_count"), rs.getInt("renamed_count"), rs.getInt("moved_count"),
            rs.getInt("disabled_count"), rs.getInt("reenabled_count"), rs.getString("operator_name"),
            rs.getObject("applied_at", LocalDateTime.class));

    private static final RowMapper<RegionSyncChange> ITEM_MAPPER = (rs, rowNum) -> new RegionSyncChange(
            rs.getString("region_code"), RegionSyncChangeType.valueOf(rs.getString("change_type")),
            RegionLevel.of(rs.getInt("level")), rs.getString("old_name"), rs.getString("new_name"),
            emptyToNull(rs.getString("old_parent_code")), emptyToNull(rs.getString("new_parent_code")),
            rs.getString("successor_code"));

    private final JdbcTemplate jdbc;
    private final String sync;
    private final String item;

    public JdbcRegionSyncStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_SYNC, DEFAULT_ITEM);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    public JdbcRegionSyncStore(JdbcTemplate bizJdbcTemplate, String sync, String item) {
        this.jdbc = bizJdbcTemplate;
        this.sync = Tables.checked(sync);
        this.item = Tables.checked(item);
    }

    /** 最新的一批，也就是字典现在的版本。一批都没有（迁移脚本的初始数据没有执行）时返回空。 */
    public Optional<RegionSyncBatch> latest() {
        return jdbc.query(latestSql(), BATCH_MAPPER).stream().findFirst();
    }

    /**
     * 记一个新批次。序号有唯一键：两个人同时生效时，后到的那个在这里撞唯一键
     * （抛 DuplicateKeyException），调用方据此让整批不生效。要在调用方的事务里。
     */
    public void insert(RegionSyncBatch batch, long operatorId) {
        jdbc.update("INSERT INTO " + sync + " (sync_id, sync_seq, version, origin, source_note, added_count, "
                + "renamed_count, moved_count, disabled_count, reenabled_count, operator_id, operator_name, applied_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3))",
                batch.syncId(), batch.syncSeq(), batch.version(), batch.origin().name(), batch.sourceNote(),
                batch.addedCount(), batch.renamedCount(), batch.movedCount(), batch.disabledCount(),
                batch.reenabledCount(), operatorId, batch.operatorName());
    }

    public Optional<RegionSyncBatch> find(long syncId) {
        return jdbc.query(findSql(), BATCH_MAPPER, syncId).stream().findFirst();
    }

    /** 记一批的逐条变化。要在调用方的事务里。 */
    public void insertItems(long syncId, List<RegionSyncChange> changes) {
        jdbc.batchUpdate("INSERT INTO " + item + " (sync_id, region_code, change_type, level, old_name, new_name, "
                + "old_parent_code, new_parent_code, successor_code) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", changes, 500,
                (ps, change) -> {
                    ps.setLong(1, syncId);
                    ps.setString(2, change.regionCode());
                    ps.setString(3, change.type().name());
                    ps.setInt(4, change.level().code());
                    ps.setString(5, change.oldName());
                    ps.setString(6, change.newName());
                    ps.setString(7, change.oldParentCode());
                    ps.setString(8, change.newParentCode());
                    ps.setString(9, change.successorCode());
                });
    }

    /** 批次，从新到旧。 */
    public KeysetPage<RegionSyncBatch> page(String cursor, int pageSize) {
        int before = cursor == null ? Integer.MAX_VALUE
                : (Integer) KeysetCursor.decode(cursor, Integer.class).get(0);
        List<RegionSyncBatch> rows = jdbc.query(pageSql(BATCH_ORDER.fetchSize(pageSize)), BATCH_MAPPER, before);
        return BATCH_ORDER.page(rows, pageSize, row -> List.of(row.syncSeq()));
    }

    /** 一批里的逐条变化，按代码升序。 */
    public KeysetPage<RegionSyncChange> itemPage(long syncId, String cursor, int pageSize) {
        List<Object> args = new ArrayList<>();
        args.add(syncId);
        if (cursor != null) {
            args.addAll(KeysetCursor.decode(cursor, String.class, String.class));
        }
        List<RegionSyncChange> rows = jdbc.query(itemPageSql(cursor != null, ITEM_ORDER.fetchSize(pageSize)),
                ITEM_MAPPER, args.toArray());
        return ITEM_ORDER.page(rows, pageSize, row -> List.of(row.regionCode(), row.type().name()));
    }

    // ---------------------------------------------------------------- 查询用的语句，执行计划的自检也用

    String latestSql() {
        // 批次表只有几行，优化器宁可扫全表；指明按序号的唯一索引倒着取第一行
        return "SELECT /*+ USE_INDEX(" + sync + ", uk_md_region_sync_seq) */ " + BATCH_COLUMNS + " FROM " + sync
                + " WHERE sync_seq >= 1 ORDER BY sync_seq DESC LIMIT 1";
    }

    String findSql() {
        return "SELECT " + BATCH_COLUMNS + " FROM " + sync + " WHERE sync_id = ?";
    }

    String pageSql(int limit) {
        return "SELECT " + BATCH_COLUMNS + " FROM " + sync + " WHERE " + BATCH_ORDER.predicate() + " ORDER BY "
                + BATCH_ORDER.orderBy() + " LIMIT " + limit;
    }

    String itemPageSql(boolean afterCursor, int limit) {
        return "SELECT " + ITEM_COLUMNS + " FROM " + item + " WHERE sync_id = ?"
                + (afterCursor ? " AND " + ITEM_ORDER.predicate() : "") + " ORDER BY " + ITEM_ORDER.orderBy()
                + " LIMIT " + limit;
    }

    private static String emptyToNull(String text) {
        return text == null || text.isEmpty() ? null : text;
    }
}
