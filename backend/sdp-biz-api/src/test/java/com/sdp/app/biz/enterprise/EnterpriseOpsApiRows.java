package com.sdp.app.biz.enterprise;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 运营侧应用级测试往正式表里写的行：只写、只删 L 线专用段（企业标识 9560000 至 9569999）里给定的一小段，
 * 不动别的行，也不依赖种子数据。购买主体的标识和它本部企业的标识用同一段里的数。
 */
final class EnterpriseOpsApiRows {

    private final JdbcTemplate jdbc;
    private final long from;
    private final long to;

    /**
     * @param from 这个测试用的企业标识段的头（含）
     * @param to   段的尾（含）
     */
    EnterpriseOpsApiRows(JdbcTemplate jdbc, long from, long to) {
        if (from < 9_560_000L || to > 9_569_999L || from > to) {
            throw new IllegalArgumentException("只能用 L 线专用段 9560000 至 9569999：" + from + " 至 " + to);
        }
        this.jdbc = jdbc;
        this.from = from;
        this.to = to;
    }

    /** 删掉这一段里的全部行：归并关系、购买主体、限流配额、状态变更事件、板块状态、企业档案。 */
    void deleteAll() {
        jdbc.update("DELETE FROM buyer_member WHERE enterprise_id BETWEEN ? AND ?", from, to);
        jdbc.update("DELETE FROM buyer_member WHERE buyer_id BETWEEN ? AND ?", from, to);
        jdbc.update("DELETE FROM buyer WHERE buyer_id BETWEEN ? AND ?", from, to);
        jdbc.update("DELETE FROM enterprise_ingest_quota WHERE enterprise_id BETWEEN ? AND ?", from, to);
        jdbc.update("DELETE FROM enterprise_status_event WHERE enterprise_id BETWEEN ? AND ?", from, to);
        jdbc.update("DELETE FROM enterprise_downstream_status WHERE enterprise_id BETWEEN ? AND ?", from, to);
        jdbc.update("DELETE FROM enterprise WHERE enterprise_id BETWEEN ? AND ?", from, to);
    }

    static String creditCode(long enterpriseId) {
        return String.format("91T%015d", enterpriseId);
    }

    void enterprise(long id, String name, boolean upstream, boolean downstream) {
        jdbc.update("INSERT INTO enterprise (enterprise_id, name, credit_code, upstream_identity, downstream_identity, "
                + "enterprise_type, source, joined_at, certified_at, cert_synced_at, profile_version, created_at, "
                + "updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, '2026-10-01 09:00:00', '2026-09-15 12:00:00', "
                + "'2026-10-01 09:00:00', 1, '2026-10-01 09:00:00', '2026-10-01 09:00:00')", id, name,
                creditCode(id), upstream ? 1 : 0, downstream ? 1 : 0, upstream ? "MANUFACTURER" : "UNDETERMINED",
                downstream ? "MILL_REFERRAL" : null);
    }

    void status(long id, String status, int version, String pausedBy, String exitRequestedAt,
            String coolingOffEndsAt) {
        jdbc.update("INSERT INTO enterprise_downstream_status (enterprise_id, status, status_version, "
                + "status_changed_at, paused_by, exit_requested_at, cooling_off_ends_at, created_at, updated_at) "
                + "VALUES (?, ?, ?, '2026-11-20 10:00:00', ?, ?, ?, '2026-10-01 09:00:00', '2026-11-20 10:00:00')",
                id, status, version, pausedBy, exitRequestedAt, coolingOffEndsAt);
    }

    /** 一条已经发出的状态变更事件。事件标识由企业标识和版本号拼出来，不会和雪花标识撞上。 */
    void event(long id, int version, String transition, String fromStatus, String toStatus, String actorType,
            Long actorUserId, String reason) {
        jdbc.update("INSERT INTO enterprise_status_event (enterprise_id, status_version, event_id, transition, "
                + "from_status, to_status, actor_type, actor_user_id, reason, occurred_at, dispatch_state, "
                + "dispatch_attempts, dispatched_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, "
                + "DATE_ADD('2026-11-01 08:00:00', INTERVAL ? DAY), 1, 1, '2026-11-20 10:00:00')", id, version,
                id * 1000 + version, transition, fromStatus, toStatus, actorType, actorUserId, reason, version);
    }

    /** 一个有效的购买主体，标识和本部企业的标识一样。 */
    void buyer(long principalEnterpriseId, String name) {
        jdbc.update("INSERT INTO buyer (buyer_id, buyer_type, name, principal_enterprise_id, status, version, "
                + "created_at, updated_at) VALUES (?, 'SINGLE', ?, ?, 'ACTIVE', 1, '2026-10-03 09:00:00', "
                + "'2026-10-03 09:00:00')", principalEnterpriseId, name, principalEnterpriseId);
    }

    String statusOf(long id) {
        return jdbc.queryForObject("SELECT CONCAT(status, '/', status_version, '/', IFNULL(paused_by, '-')) "
                + "FROM enterprise_downstream_status WHERE enterprise_id = ?", String.class, id);
    }

    int eventsOf(long id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM enterprise_status_event WHERE enterprise_id = ?",
                Integer.class, id);
        return count == null ? 0 : count;
    }

    int quotaRowsOf(long id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM enterprise_ingest_quota WHERE enterprise_id = ?",
                Integer.class, id);
        return count == null ? 0 : count;
    }

    int openAffiliationsOf(long id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM buyer_member WHERE enterprise_id = ? "
                + "AND status IN ('PENDING_REVIEW', 'ACTIVE')", Integer.class, id);
        return count == null ? 0 : count;
    }
}
