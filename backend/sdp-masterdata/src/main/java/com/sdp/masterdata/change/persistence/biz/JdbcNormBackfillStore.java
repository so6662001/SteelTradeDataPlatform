package com.sdp.masterdata.change.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.masterdata.change.NormBackfillBatch;
import com.sdp.masterdata.change.NormBackfillBatchStatus;
import com.sdp.masterdata.change.NormBackfillItem;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 归一回补批次和待回补项（业务库的 norm_backfill_batch、norm_backfill_item）。
 * 这里只有建批次、挂待回补项、补上变更日志标识和查询；执行结果由批次的执行（T-M4-10）写。
 */
public final class JdbcNormBackfillStore {

    public static final String DEFAULT_BATCH = "norm_backfill_batch";
    public static final String DEFAULT_ITEM = "norm_backfill_item";

    private static final String BATCH_COLUMNS = "batch_id, effective_date, status, started_at, finished_at, note, "
            + "created_at";
    private static final String ITEM_COLUMNS = "item_id, batch_id, change_id, change_no, op_index, change_type, "
            + "product_id, product_name, change_text, target_spec, handler_id, handler_name, reviewer_id, "
            + "reviewer_name, reviewed_at, change_effective_date, dim_log_id, carried_from_batch_id, "
            + "enterprise_count, row_count, done_note, miss_note";
    private static final KeysetSpec BATCH_ORDER = KeysetSpec.descending("effective_date");
    private static final KeysetSpec ITEM_ORDER = KeysetSpec.ascending("item_id");

    private static final RowMapper<NormBackfillBatch> BATCH = (rs, rowNum) -> new NormBackfillBatch(
            rs.getLong("batch_id"), rs.getObject("effective_date", LocalDate.class),
            NormBackfillBatchStatus.valueOf(rs.getString("status")), rs.getObject("started_at", LocalDateTime.class),
            rs.getObject("finished_at", LocalDateTime.class), rs.getString("note"),
            rs.getObject("created_at", LocalDateTime.class));

    private static final RowMapper<NormBackfillItem> ITEM = (rs, rowNum) -> new NormBackfillItem(
            rs.getLong("item_id"), rs.getLong("batch_id"), rs.getLong("change_id"), rs.getString("change_no"),
            rs.getInt("op_index"), rs.getString("change_type"), rs.getLong("product_id"),
            rs.getString("product_name"), rs.getString("change_text"), rs.getString("target_spec"),
            rs.getLong("handler_id"), rs.getString("handler_name"), rs.getLong("reviewer_id"),
            rs.getString("reviewer_name"), rs.getObject("reviewed_at", LocalDateTime.class),
            rs.getObject("change_effective_date", LocalDate.class), rs.getObject("dim_log_id", Long.class),
            rs.getObject("carried_from_batch_id", Long.class), rs.getObject("enterprise_count", Integer.class),
            rs.getObject("row_count", Long.class), rs.getString("done_note"), rs.getString("miss_note"));

    private final JdbcTemplate jdbc;
    private final String batch;
    private final String item;

    public JdbcNormBackfillStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_BATCH, DEFAULT_ITEM);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    public JdbcNormBackfillStore(JdbcTemplate bizJdbcTemplate, String batch, String item) {
        this.jdbc = bizJdbcTemplate;
        this.batch = ChangeTables.checked(batch);
        this.item = ChangeTables.checked(item);
    }

    public Optional<NormBackfillBatch> findBatch(long batchId) {
        return jdbc.query(findBatchSql(), BATCH, batchId).stream().findFirst();
    }

    public Optional<NormBackfillBatch> findBatchByDate(LocalDate effectiveDate) {
        return jdbc.query(findBatchByDateSql(), BATCH, effectiveDate).stream().findFirst();
    }

    /** 建一个待执行的批次。同一个回补生效日已经有了会撞唯一键，调用方重新读。 */
    public void insertBatch(long batchId, LocalDate effectiveDate, LocalDateTime now) {
        jdbc.update("INSERT INTO " + batch + " (batch_id, effective_date, status, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?)", batchId, effectiveDate, NormBackfillBatchStatus.PENDING.name(), now, now);
    }

    /** 批次，回补生效日从新到旧。 */
    public KeysetPage<NormBackfillBatch> pageBatches(String cursor, int pageSize) {
        LocalDate before = cursor == null ? LocalDate.of(9999, 12, 31)
                : (LocalDate) KeysetCursor.decode(cursor, LocalDate.class).get(0);
        List<NormBackfillBatch> rows = jdbc.query(pageBatchesSql(BATCH_ORDER.fetchSize(pageSize)), BATCH, before);
        return BATCH_ORDER.page(rows, pageSize, row -> List.of(row.effectiveDate()));
    }

    public void insertItem(NormBackfillItem row, LocalDateTime now) {
        jdbc.update("INSERT INTO " + item + " (item_id, batch_id, change_id, change_no, op_index, change_type, "
                + "product_id, product_name, change_text, target_spec, handler_id, handler_name, reviewer_id, "
                + "reviewer_name, reviewed_at, change_effective_date, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", row.itemId(), row.batchId(),
                row.changeId(), row.changeNo(), row.opIndex(), row.changeType(), row.productId(),
                ChangeTables.limit(row.productName(), 64), ChangeTables.limit(row.changeText(), 256),
                ChangeTables.limit(row.targetSpec(), 64), row.handlerId(), ChangeTables.limit(row.handlerName(), 64),
                row.reviewerId(), ChangeTables.limit(row.reviewerName(), 64), row.reviewedAt(),
                row.changeEffectiveDate(), now, now);
    }

    /** 变更生效了：给这张变更单这个操作的待回补项补上变更日志的标识。返回改了几行。 */
    public int bindLog(long changeId, int opIndex, long dimLogId, LocalDateTime now) {
        return jdbc.update("UPDATE " + item + " SET dim_log_id = ?, updated_at = ? "
                + "WHERE change_id = ? AND op_index = ? AND dim_log_id IS NULL", dimLogId, now, changeId, opIndex);
    }

    /** 一个批次的待回补项，按生成的先后。 */
    public KeysetPage<NormBackfillItem> pageItems(long batchId, String cursor, int pageSize) {
        long after = cursor == null ? 0L : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<NormBackfillItem> rows = jdbc.query(pageItemsSql(ITEM_ORDER.fetchSize(pageSize)), ITEM, batchId, after);
        return ITEM_ORDER.page(rows, pageSize, row -> List.of(row.itemId()));
    }

    /** 一张变更单生成的待回补项。 */
    public List<NormBackfillItem> itemsOfChange(long changeId) {
        return jdbc.query(itemsOfChangeSql(), ITEM, changeId);
    }

    public int countItems(long batchId) {
        Integer count = jdbc.queryForObject(countItemsSql(), Integer.class, batchId);
        return count == null ? 0 : count;
    }

    String findBatchSql() {
        return "SELECT " + BATCH_COLUMNS + " FROM " + batch + " WHERE batch_id = ?";
    }

    String findBatchByDateSql() {
        return "SELECT " + BATCH_COLUMNS + " FROM " + batch + " WHERE effective_date = ?";
    }

    String pageBatchesSql(int limit) {
        // 带上下界：第一页也是回补生效日这个唯一索引上的一段范围
        return "SELECT /*+ USE_INDEX(" + batch + ", uk_norm_backfill_batch_date) */ " + BATCH_COLUMNS + " FROM "
                + batch + " WHERE effective_date >= '2000-01-01' AND " + BATCH_ORDER.predicate() + " ORDER BY "
                + BATCH_ORDER.orderBy() + " LIMIT " + limit;
    }

    String pageItemsSql(int limit) {
        return "SELECT /*+ USE_INDEX(" + item + ", idx_norm_backfill_item_batch) */ " + ITEM_COLUMNS + " FROM "
                + item + " WHERE batch_id = ? AND " + ITEM_ORDER.predicate() + " ORDER BY batch_id, "
                + ITEM_ORDER.orderBy() + " LIMIT " + limit;
    }

    String itemsOfChangeSql() {
        return "SELECT /*+ USE_INDEX(" + item + ", uk_norm_backfill_item_op) */ " + ITEM_COLUMNS + " FROM " + item
                + " WHERE change_id = ? ORDER BY change_id, op_index, batch_id LIMIT 1000";
    }

    String countItemsSql() {
        return "SELECT /*+ USE_INDEX(" + item + ", idx_norm_backfill_item_batch) */ COUNT(*) FROM " + item
                + " WHERE batch_id = ?";
    }
}
