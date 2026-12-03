package com.sdp.access.price.persistence.biz;

import com.sdp.access.price.PricePurgeRequest;
import com.sdp.common.paging.KeysetSpec;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 清除请求表 price_purge_request 的存取。只有插入、查询和把状态往前推（已登记 → 已交出去 → 已清除完），不删。
 * 推状态是带原状态条件的更新：跳不过去，也退不回来。
 */
public final class JdbcPricePurgeStore {

    public static final String DEFAULT_TABLE = "price_purge_request";

    /** 请求翻页的顺序：新的在前。 */
    public static final KeysetSpec ORDER = KeysetSpec.descending("request_id");

    private static final String COLUMNS = "request_id, enterprise_id, range_type, before_date, status, requested_by, "
            + "requested_by_name, requested_at, dispatched_at, completed_at";

    private static final RowMapper<PricePurgeRequest> MAPPER = (rs, rowNum) -> new PricePurgeRequest(
            rs.getLong("request_id"), rs.getLong("enterprise_id"),
            PricePurgeRequest.Range.valueOf(rs.getString("range_type")), rs.getObject("before_date", LocalDate.class),
            PricePurgeRequest.Status.valueOf(rs.getString("status")), rs.getLong("requested_by"),
            rs.getString("requested_by_name"), rs.getObject("requested_at", LocalDateTime.class),
            rs.getObject("dispatched_at", LocalDateTime.class), rs.getObject("completed_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;
    private final String findSql;
    private final String pageSql;
    private final String pageAfterSql;
    private final String undispatchedSql;
    private final String dispatchedSql;
    private final String completedSql;

    public JdbcPricePurgeStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_TABLE);
    }

    /**
     * @param table 表名。正式运行是 {@link #DEFAULT_TABLE}；能换只是为了集成测试用临时表（it_prc_ 开头）
     */
    public JdbcPricePurgeStore(JdbcTemplate bizJdbcTemplate, String table) {
        JdbcPriceUploadStore.requireName(table);
        this.jdbcTemplate = bizJdbcTemplate;
        this.insertSql = "INSERT INTO " + table + " (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.findSql = "SELECT " + COLUMNS + " FROM " + table + " WHERE request_id = ?";
        String pageHead = "SELECT /*+ USE_INDEX(" + table + ", idx_price_purge_request_ent) */ " + COLUMNS
                + " FROM " + table + " WHERE enterprise_id = ?";
        String pageTail = " ORDER BY " + ORDER.orderBy() + " LIMIT ?";
        this.pageSql = pageHead + pageTail;
        this.pageAfterSql = pageHead + " AND " + ORDER.predicate() + pageTail;
        this.undispatchedSql = "SELECT /*+ USE_INDEX(" + table + ", idx_price_purge_request_status) */ " + COLUMNS
                + " FROM " + table + " WHERE status = 'REQUESTED' ORDER BY request_id LIMIT ?";
        this.dispatchedSql = "UPDATE " + table + " SET status = 'DISPATCHED', dispatched_at = ? "
                + "WHERE request_id = ? AND status = 'REQUESTED'";
        this.completedSql = "UPDATE " + table + " SET status = 'COMPLETED', completed_at = ? "
                + "WHERE request_id = ? AND status = 'DISPATCHED'";
    }

    public void insert(PricePurgeRequest request) {
        jdbcTemplate.update(insertSql, request.requestId(), request.enterpriseId(), request.range().name(),
                request.beforeDate(), request.status().name(), request.requestedBy(), request.requestedByName(),
                request.requestedAt(), request.dispatchedAt(), request.completedAt());
    }

    public Optional<PricePurgeRequest> find(long requestId) {
        return jdbcTemplate.query(findSql, MAPPER, requestId).stream().findFirst();
    }

    /**
     * 一家企业提交过的清除请求，新的在前。
     *
     * @param afterRequestId 上一页最后一条的标识；第一页为 null
     * @param fetchSize      取多少行（一页的大小加 1）
     */
    public List<PricePurgeRequest> page(long enterpriseId, Long afterRequestId, int fetchSize) {
        return afterRequestId == null ? jdbcTemplate.query(pageSql, MAPPER, enterpriseId, fetchSize)
                : jdbcTemplate.query(pageAfterSql, MAPPER, enterpriseId, afterRequestId, fetchSize);
    }

    /** 停在已登记、消息还没有交出去的请求，先提交的在前。 */
    public List<PricePurgeRequest> undispatched(int limit) {
        return jdbcTemplate.query(undispatchedSql, MAPPER, limit);
    }

    /** 已登记 → 已交出去。不是已登记的不改，返回 false。 */
    public boolean markDispatched(long requestId, LocalDateTime at) {
        return jdbcTemplate.update(dispatchedSql, at, requestId) == 1;
    }

    /** 已交出去 → 已清除完。不是已交出去的不改，返回 false。给清除的执行方（数据处理服务，T-M2-06、T-M2-11）用。 */
    public boolean markCompleted(long requestId, LocalDateTime at) {
        return jdbcTemplate.update(completedSql, at, requestId) == 1;
    }

    /** 这个类用到的全部语句（名字 → SQL），给执行计划自检用。 */
    Map<String, String> statements() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("insert", insertSql);
        all.put("find", findSql);
        all.put("page", pageSql);
        all.put("pageAfter", pageAfterSql);
        all.put("undispatched", undispatchedSql);
        all.put("markDispatched", dispatchedSql);
        all.put("markCompleted", completedSql);
        return all;
    }
}
