package com.sdp.app.processor.accesslog;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCallLogCodec;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.mq.MqMessage;
import com.sdp.common.mq.RemotingMqClient;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.mq.ItMq;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 把数据处理服务真的起起来，用它自己的账号连测试环境的 TiDB，从真的 RocketMQ 里收调用记录写进调用日志表。
 * 消息是照网关的写法（{@link AccessCallLogCodec}）发的；网关那一头发没发、发的是什么，由网关的 GatewayOpenApiIT 查。
 *
 * <p>往共用环境里放的东西：企业 9636000 至 9636099 的调用日志（几十行），开始前和结束后都删掉；
 * 一个 IT_GW_PROC_CALL_LOG 开头的主题和它的消费组，名字后面接着这个测试进程的记号（每次运行都不同，
 * 免得取到以前的运行留在同名主题里的消息），结束后删掉。查和删用迁移账号（数据处理服务的账号对这张表只能插入）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "sdp.processor.access-log.idle-wait=100ms",
    "sdp.processor.access-log.error-backoff=200ms"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class AccessCallLogConsumerIT {

    private static final String TOPIC = ItMq.topicName("IT_GW_PROC_CALL_LOG");
    private static final String GROUP = ItMq.groupName("GID_IT_GW_PROC_CALL_LOG");
    private static final long FIRST = 9_636_000L;
    private static final long LAST = 9_636_099L;
    private static final AtomicLong NEXT_CALL = new AtomicLong(System.currentTimeMillis() << 12);

    private static ItMq mq;
    private static RemotingMqClient sender;
    private static HikariDataSource dataSource;
    private static JdbcTemplate admin;

    private static AccessCallLogConsumer started;

    @Autowired
    private AccessCallLogConsumer consumer;

    @BeforeEach
    void remember() {
        started = consumer;
    }

    @BeforeAll
    static void prepare() {
        SdpTestEnv env = SdpTestEnv.get();
        env.requireUp();
        mq = ItMq.connect();
        mq.createTopic(TOPIC, 4);
        sender = ItMq.client();
        dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(env.tidbUrl(SdpDatabase.BIZ));
        dataSource.setUsername(env.tidbAdminAccount());
        dataSource.setPassword(env.tidbPassword(env.tidbAdminAccount()));
        dataSource.setMaximumPoolSize(2);
        dataSource.setMinimumIdle(0);
        dataSource.setPoolName("it-gw-proc-admin");
        dataSource.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        dataSource.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        admin = new JdbcTemplate(dataSource);
        deleteOwnRows();
    }

    /**
     * 先把被测应用里收消息的线程停掉再删主题和消费组：应用要到整个测试进程结束才关，
     * 线程还在取的话，消费组刚删掉又会被它登记回来，留在共用的消息服务上。
     */
    @AfterAll
    static void cleanUp() {
        try {
            if (started != null) {
                started.stop();
            }
            if (admin != null) {
                deleteOwnRows();
                assertThat(ownRows()).as("测试企业的调用日志删干净了").isZero();
            }
        } finally {
            if (dataSource != null) {
                dataSource.close();
            }
            if (sender != null) {
                sender.close();
            }
            if (mq != null) {
                try {
                    mq.deleteTopic(TOPIC);
                    mq.deleteGroup(GROUP);
                    assertThat(mq.topics()).as("测试主题删掉了").doesNotContain(TOPIC);
                    assertThat(mq.groups()).as("测试消费组删掉了").doesNotContain(GROUP);
                } finally {
                    mq.close();
                }
            }
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("sdp.mq.name-server", ItMq::nameServerAddress);
        registry.add("sdp.processor.access-log.topic", () -> TOPIC);
        registry.add("sdp.processor.access-log.group", () -> GROUP);
    }

    private static void deleteOwnRows() {
        admin.update("DELETE FROM access_call_log WHERE enterprise_id BETWEEN ? AND ? LIMIT 10000", FIRST, LAST);
    }

    private static int ownRows() {
        return admin.queryForObject("SELECT COUNT(*) FROM access_call_log WHERE enterprise_id BETWEEN ? AND ?",
                Integer.class, FIRST, LAST);
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0);
    }

    private static AccessCallRecord record(long enterpriseId, AccessEnv env, int resultCode, String message) {
        return new AccessCallRecord(NEXT_CALL.incrementAndGet(), enterpriseId, env, 77L, "IT_ERP", now(),
                "POST /it/upload", resultCode == 0 ? "B-1" : null, resultCode == 0 ? 3 : null,
                resultCode == 0 ? 202 : 401, resultCode, message, List.of(), 12, "it-req-" + enterpriseId);
    }

    private static void send(List<AccessCallRecord> records) {
        sender.send(new MqMessage(TOPIC, null, null, Map.of(), AccessCallLogCodec.encode(records)), null);
    }

    private static List<Map<String, Object>> rowsOf(long enterpriseId) {
        return admin.queryForList("SELECT call_id, env, app_id, source_system, api, batch_no, row_count, http_status, "
                + "result_code, result_message, success, duration_ms, request_id, call_date FROM access_call_log "
                + "WHERE enterprise_id = ? ORDER BY call_id", enterpriseId);
    }

    private static List<Map<String, Object>> awaitRows(long enterpriseId, int count) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 20_000;
        List<Map<String, Object>> rows = rowsOf(enterpriseId);
        while (rows.size() < count && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
            rows = rowsOf(enterpriseId);
        }
        return rows;
    }

    @Test
    void 网关发来的调用记录_用数据处理服务自己的账号写进了调用日志表() throws Exception {
        long enterpriseId = FIRST + 1;
        AccessCallRecord ok = record(enterpriseId, AccessEnv.PROD, 0, "成功");
        AccessCallRecord rejected = record(enterpriseId, AccessEnv.SANDBOX, 1002, "签名错误");

        send(List.of(ok, rejected));

        List<Map<String, Object>> rows = awaitRows(enterpriseId, 2);
        assertThat(consumer.isRunning()).isTrue();
        assertThat(rows).hasSize(2);
        Map<String, Object> first = rows.get(0);
        assertThat(first.get("call_id")).isEqualTo(ok.callId());
        assertThat(first.get("env")).isEqualTo("PROD");
        assertThat(first.get("app_id")).isEqualTo(77L);
        assertThat(first.get("source_system")).isEqualTo("IT_ERP");
        assertThat(first.get("api")).isEqualTo("POST /it/upload");
        assertThat(first.get("batch_no")).isEqualTo("B-1");
        assertThat(first.get("row_count")).isEqualTo(3);
        assertThat(first.get("http_status")).isEqualTo(202);
        assertThat(first.get("result_code")).isEqualTo(0);
        assertThat(((Number) first.get("success")).intValue()).isEqualTo(1);
        assertThat(first.get("request_id")).isEqualTo("it-req-" + enterpriseId);
        assertThat(first.get("call_date").toString()).isEqualTo(ok.calledAt().toLocalDate().toString());
        Map<String, Object> second = rows.get(1);
        assertThat(second.get("env")).isEqualTo("SANDBOX");
        assertThat(second.get("result_code")).isEqualTo(1002);
        assertThat(second.get("result_message")).isEqualTo("签名错误");
        assertThat(((Number) second.get("success")).intValue()).isZero();
        assertThat(second.get("batch_no")).isNull();
        assertThat(second.get("row_count")).isNull();
    }

    @Test
    void 同一批记录发了两遍_库里只有一份_后面的消息照常写() throws Exception {
        long enterpriseId = FIRST + 2;
        List<AccessCallRecord> batch = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            batch.add(record(enterpriseId, AccessEnv.PROD, 0, "成功"));
        }
        long duplicatesBefore = consumer.duplicates();

        send(batch);
        assertThat(awaitRows(enterpriseId, 5)).hasSize(5);
        // 第二遍里夹一条新的：重复的五条跳过，新的一条要写进去
        List<AccessCallRecord> again = new ArrayList<>(batch);
        AccessCallRecord fresh = record(enterpriseId, AccessEnv.PROD, 0, "成功");
        again.add(fresh);
        send(again);

        List<Map<String, Object>> rows = awaitRows(enterpriseId, 6);
        assertThat(rows).hasSize(6);
        assertThat(rows).extracting(row -> row.get("call_id")).doesNotHaveDuplicates().contains(fresh.callId());
        assertThat(consumer.duplicates() - duplicatesBefore).isEqualTo(5);
    }

    @Test
    void 读不懂的消息丢掉_后面的照常写() throws Exception {
        long enterpriseId = FIRST + 3;
        long droppedBefore = consumer.dropped();

        sender.send(new MqMessage(TOPIC, null, null, Map.of(), "不是调用记录".getBytes(StandardCharsets.UTF_8)), null);
        send(List.of(record(enterpriseId, AccessEnv.PROD, 0, "成功")));

        assertThat(awaitRows(enterpriseId, 1)).hasSize(1);
        long deadline = System.currentTimeMillis() + 10_000;
        while (consumer.dropped() == droppedBefore && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertThat(consumer.dropped() - droppedBefore).isEqualTo(1);
    }
}
