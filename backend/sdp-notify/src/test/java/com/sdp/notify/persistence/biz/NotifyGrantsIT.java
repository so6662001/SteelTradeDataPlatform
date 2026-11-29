package com.sdp.notify.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyTables;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 数据库账号的边界，用各应用的真实账号对着正式的表验证：
 * 上游查询服务、下游业务服务、数据处理服务只能往发件箱里插入，读不了、改不了、删不了，也碰不了通知组件的其他表；
 * 开放接入网关、每日聚合服务连插入都不行；业务后台什么都能做。
 *
 * <p>查询的断言都点名了列：这个版本的 TiDB 对“没有点到任何列”的查询（SELECT COUNT(*) FROM 表，不带条件）不查表级权限，
 * 只要账号在这个库里有任何一张表的权限就能数出行数。这是环境的现状，不是通知组件放开的，已经写进汇报。
 *
 * <p>这里往正式的发件箱里写的行：企业标识在 E 线的测试段里，处理时间在 2099 年（不会被任何实例取走投递），用完由迁移账号删掉。
 */
@SdpIntegrationTest
class NotifyGrantsIT {

    private static final NotifyTables TABLES = NotifyTables.standard();
    private static final LocalDateTime NEVER_DUE = LocalDateTime.of(2099, 1, 1, 0, 0);
    private static final long ENTERPRISE = NotifyItDb.FIRST_ENTERPRISE + 9_901;

    private final JdbcTemplate admin = NotifyItDb.admin();

    @AfterEach
    void removeMyRows() {
        admin.update("DELETE FROM notify_outbox WHERE enterprise_id = ? AND source_app = 'it-notify-grants'",
                ENTERPRISE);
    }

    private static JdbcNotifyOutboxStore.Row row(String dedupKey) {
        NotificationRequest request = NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)
                .enterprise(ENTERPRISE).dedupKey(dedupKey).variable("result", "通过").build();
        return new JdbcNotifyOutboxStore.Row(NotifyItDb.ids().nextId(), request.enterpriseKey(),
                request.event().code(), LocalDate.of(2026, 11, 29), dedupKey, "{\"variables\":{\"result\":\"通过\"}}",
                "it-notify-grants", 0, NEVER_DUE, LocalDateTime.of(2026, 11, 29, 12, 0));
    }

    private int myRows() {
        return admin.queryForObject("SELECT COUNT(*) FROM notify_outbox WHERE enterprise_id = ? "
                + "AND source_app = 'it-notify-grants'", Integer.class, ENTERPRISE);
    }

    @ParameterizedTest
    @EnumSource(value = SdpApp.class, names = {"UPSTREAM_API", "DOWNSTREAM_API", "PROCESSOR"})
    void 能发布的三个应用_只能往发件箱里插入_读改删都不行_别的通知表碰不了(SdpApp app) {
        JdbcTemplate jdbc = NotifyItDb.as(app);
        JdbcNotifyOutboxStore store = new JdbcNotifyOutboxStore(jdbc);
        JdbcNotifyOutboxStore.Row row = row("grant-" + app.name());

        store.insertAll(List.of(row));
        assertThat(myRows()).isEqualTo(1);

        assertDenied(() -> store.findDue(NEVER_DUE.plusDays(1), 10));
        assertDenied(() -> store.stateOf(row.outboxId()));
        assertDenied(() -> store.delete(row.outboxId()));
        assertDenied(() -> store.reschedule(row.outboxId(), 1, NEVER_DUE, ""));
        assertDenied(() -> store.markDead(row.outboxId(), 1, ""));
        assertThat(myRows()).as("行还在，没有被改也没有被删").isEqualTo(1);
        assertThat(admin.queryForObject("SELECT state FROM notify_outbox WHERE outbox_id = ?", String.class,
                row.outboxId())).isEqualTo("PENDING");

        assertDenied(() -> jdbc.queryForList("SELECT event_code FROM " + TABLES.template() + " LIMIT 1"));
        assertDenied(() -> jdbc.queryForList("SELECT event_id FROM " + TABLES.event() + " LIMIT 1"));
        assertDenied(() -> jdbc.queryForList("SELECT delivery_id FROM " + TABLES.delivery() + " LIMIT 1"));
        assertDenied(() -> jdbc.queryForList("SELECT attempt_id FROM " + TABLES.attempt() + " LIMIT 1"));
        assertDenied(() -> jdbc.queryForList("SELECT payload FROM " + TABLES.sendQueue() + " LIMIT 1"));
        assertDenied(() -> jdbc.queryForList("SELECT title, body FROM " + TABLES.inbox() + " LIMIT 1"));
        assertDenied(() -> jdbc.queryForList("SELECT payload FROM " + TABLES.outbox() + " LIMIT 1"));
        assertDenied(() -> jdbc.update("DELETE FROM " + TABLES.inbox() + " WHERE enterprise_id = ? LIMIT 1",
                ENTERPRISE));
        assertDenied(() -> jdbc.update("INSERT INTO notify_inbox (enterprise_id, msg_date, message_id, user_id, "
                + "portal_side, event_code, event_id, level, title, body, link_page, read_flag, read_at, created_at) "
                + "VALUES (?, '2026-11-29', 1, 1, 'UPSTREAM', 'X', 1, 'INFO', '伪造', '伪造', '', 0, NULL, NOW(3))",
                ENTERPRISE));
        assertDenied(() -> jdbc.update("UPDATE notify_template SET enabled = 0 WHERE event_code = 'X'"));
    }

    @Test
    void 每日聚合服务对业务库只读_看得见发件箱但插不进去() {
        JdbcTemplate jdbc = NotifyItDb.as(SdpApp.AGGREGATOR);
        JdbcNotifyOutboxStore store = new JdbcNotifyOutboxStore(jdbc);

        assertDenied(() -> store.insertAll(List.of(row("grant-aggregator"))));
        assertThat(myRows()).isZero();
        assertThat(store.findDue(LocalDateTime.of(2000, 1, 1, 0, 0), 1)).as("库级的只读权限照旧").isEmpty();
        assertDenied(() -> store.delete(1L));
    }

    @Test
    void 开放接入网关碰不了通知组件的任何表() {
        JdbcTemplate jdbc = NotifyItDb.as(SdpApp.GATEWAY);
        JdbcNotifyOutboxStore store = new JdbcNotifyOutboxStore(jdbc);

        assertDenied(() -> store.insertAll(List.of(row("grant-gateway"))));
        assertDenied(() -> store.findDue(NEVER_DUE, 1));
        assertDenied(() -> jdbc.queryForList("SELECT title, body FROM notify_inbox LIMIT 1"));
        assertDenied(() -> jdbc.queryForList("SELECT payload FROM notify_outbox LIMIT 1"));
        assertThat(myRows()).isZero();
    }

    @Test
    void 业务后台对发件箱能读能改能删() {
        JdbcNotifyOutboxStore store = new JdbcNotifyOutboxStore(NotifyItDb.as(SdpApp.BIZ_API));
        JdbcNotifyOutboxStore.Row row = row("grant-biz");

        store.insertAll(List.of(row));
        assertThat(store.stateOf(row.outboxId())).containsExactly("PENDING");
        store.reschedule(row.outboxId(), 1, NEVER_DUE.plusDays(1), "IT");
        store.markDead(row.outboxId(), 2, "IT");
        assertThat(store.stateOf(row.outboxId())).containsExactly("DEAD");
        assertThat(store.delete(row.outboxId())).as("DEAD 的行投递不会去删").isFalse();
    }

    private static void assertDenied(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("command denied");
    }
}
