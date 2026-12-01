package com.sdp.app.gateway.uploadrule;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessKeyGenerator;
import com.sdp.access.AccessSecretPlain;
import com.sdp.access.AccessSecretVault;
import com.sdp.access.AccessSecretVault.Sealed;
import com.sdp.access.gateway.AccessSignature;
import com.sdp.app.gateway.redis.RedisClient;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.crypto.LocalMasterKeyPort;
import com.sdp.common.mq.RemotingMqClient;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.mq.ItMq;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * “生效规则拉取”的网关集成测试用到的外部东西，都带这条线（7A，T-M2-04）自己的记号，开始时建、结束时删干净：
 * <ul>
 *   <li>TiDB 正式表里企业 9657000 至 9657099 的行（接入应用、密钥、板块状态、限流配额、粒度切换、规则版本），用测试环境的管理员账号写；</li>
 *   <li>Redis 里 it:rul:gw:随机串: 下面的键，按前缀逐个删，不清库；</li>
 *   <li>RocketMQ 的三个 IT_RUL_GW_ 开头的主题和 GID_IT_RUL_GW_ 开头的消费组。名字后面接着这个测试进程的记号
 *       （{@link ItMq#topicName}、{@link ItMq#groupName}），每次运行都不同：
 *       消息服务异常重启以后会把已经删掉的同名主题的旧消息重新分发出来，用固定的名字会收到前几轮的消息。</li>
 * </ul>
 * 照 6D 线“上传设置查询”的 UploadSettingItStack 写的；不直接用它和 6C 线的 GatewayItStack：它们的企业标识段、键前缀、主题名是那两条线的。
 */
final class UploadRuleItStack implements AutoCloseable {

    static final long FIRST = 9_657_000L;
    static final long LAST = 9_657_099L;
    static final String REDIS_PREFIX = "it:rul:gw:";
    static final String TOPIC_BASE = "IT_RUL_GW_";
    static final String GROUP_BASE = "GID_IT_RUL_GW_";

    private static final String[] TABLES = {"upload_rule_version", "upload_grain_switch", "access_app_secret", "access_app",
        "enterprise_ingest_quota", "enterprise_downstream_status"};

    private final String redisPrefix = REDIS_PREFIX + UUID.randomUUID().toString().substring(0, 8) + ":";
    private final RedisClient redis;
    private final ItMq mq;
    private final RemotingMqClient mqClient;
    private final HikariDataSource dataSource;
    private final JdbcTemplate admin;
    private final AccessSecretVault vault;
    private final AccessKeyGenerator generator = new AccessKeyGenerator();
    private final AtomicLong sequence = new AtomicLong();

    /** 一个接入应用和它的密钥明文（当场随机生成的）。 */
    record App(long appId, String appKey, long enterpriseId, AccessEnv env, String sourceSystem, String secret) {

        Map<String, String> sign(String method, String pathWithQuery, long timestamp, String nonce) {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-App-Key", appKey);
            headers.put("X-Timestamp", String.valueOf(timestamp));
            headers.put("X-Nonce", nonce);
            headers.put("X-Signature", AccessSignature.sign(
                    AccessSignature.keyOf(secret.getBytes(StandardCharsets.UTF_8)),
                    AccessSignature.signingString(method, pathWithQuery, String.valueOf(timestamp), nonce,
                            new byte[0])));
            return headers;
        }

        @Override
        public String toString() {
            return "App{" + appKey + "}";
        }
    }

    UploadRuleItStack() {
        SdpTestEnv env = SdpTestEnv.get();
        env.requireUp();
        this.redis = new RedisClient(env.host() + ":" + env.value("REDIS_PORT"), env.value("REDIS_PASSWORD"), 0,
                Duration.ofSeconds(2), Duration.ofSeconds(2), 4);
        this.mq = ItMq.connect();
        for (String topic : topics()) {
            mq.deleteTopic(topic);
            mq.createTopic(topic, 4);
        }
        this.mqClient = ItMq.client();
        this.vault = new AccessSecretVault(new LocalMasterKeyPort(env.localMasterKey()));
        this.dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(env.tidbUrl(SdpDatabase.BIZ));
        dataSource.setUsername(env.tidbAdminAccount());
        dataSource.setPassword(env.tidbPassword(env.tidbAdminAccount()));
        dataSource.setMaximumPoolSize(2);
        dataSource.setMinimumIdle(0);
        dataSource.setPoolName("it-rul-gw-admin");
        dataSource.addDataSourceProperty("characterEncoding", "UTF-8");
        dataSource.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        dataSource.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        this.admin = new JdbcTemplate(dataSource);
        deleteOwnRows();
    }

    static String ingestTopic() {
        return ItMq.topicName(TOPIC_BASE + "INGEST");
    }

    static String sandboxTopic() {
        return ItMq.topicName(TOPIC_BASE + "INGEST_SBX");
    }

    static String callLogTopic() {
        return ItMq.topicName(TOPIC_BASE + "CALL_LOG");
    }

    /** 测试自己收调用记录用的消费组。 */
    static String callLogGroup() {
        return ItMq.groupName(GROUP_BASE + "LOG");
    }

    static List<String> topics() {
        return List.of(ingestTopic(), sandboxTopic(), callLogTopic());
    }

    String redisPrefix() {
        return redisPrefix;
    }

    RemotingMqClient mqClient() {
        return mqClient;
    }

    JdbcTemplate admin() {
        return admin;
    }

    /** 把被测的网关指到这些东西上。 */
    void register(DynamicPropertyRegistry registry) {
        SdpTestEnv env = SdpTestEnv.get();
        registry.add("sdp.gateway.redis.address", () -> env.host() + ":" + env.value("REDIS_PORT"));
        registry.add("sdp.gateway.redis.password", () -> env.value("REDIS_PASSWORD"));
        registry.add("sdp.gateway.redis.key-prefix", this::redisPrefix);
        registry.add("sdp.mq.name-server", ItMq::nameServerAddress);
        registry.add("sdp.gateway.ingest.topic", UploadRuleItStack::ingestTopic);
        registry.add("sdp.gateway.ingest.sandbox-topic", UploadRuleItStack::sandboxTopic);
        registry.add("sdp.gateway.call-log.topic", UploadRuleItStack::callLogTopic);
    }

    private static void own(long enterpriseId) {
        if (enterpriseId < FIRST || enterpriseId > LAST) {
            throw new IllegalArgumentException("企业 " + enterpriseId + " 不在这个测试的范围 " + FIRST + " 至 " + LAST);
        }
    }

    /** 建一个启用的应用和一把现行的密钥（有效期一年）。应用的创建时间由调用方给，没有切换过时粒度从这一天算起。 */
    App app(long enterpriseId, AccessEnv env, String sourceSystem, LocalDateTime createdAt) {
        own(enterpriseId);
        long n = sequence.incrementAndGet();
        long appId = enterpriseId * 1000 + n;
        long secretId = enterpriseId * 1000 + 500 + n;
        String appKey = generator.newAppKey(env);
        AccessSecretPlain secret = generator.newSecret(env);
        Sealed sealed = vault.seal(enterpriseId, secretId, 1, secret);
        admin.update("INSERT INTO access_app (app_id, enterprise_id, env, app_key, app_name, source_system, "
                + "source_system_name, status, ip_whitelist_enabled, ip_whitelist, rotation_ends_at, disabled_by, "
                + "app_version, created_by, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, '生效规则拉取集成测试的应用', ?, '测试系统', 'ENABLED', 0, '', NULL, NULL, 1, 1, ?, ?)",
                appId, enterpriseId, env.name(), appKey, sourceSystem, createdAt, createdAt);
        admin.update("INSERT INTO access_app_secret (secret_id, app_id, enterprise_id, env, secret_seq, status, "
                + "secret_cipher, master_key_id, secret_tail, expires_at, retire_at, retired_at, created_by, "
                + "created_at, updated_at) VALUES (?, ?, ?, ?, 1, 'ACTIVE', ?, ?, ?, ?, NULL, NULL, 1, NOW(3), NOW(3))",
                secretId, appId, enterpriseId, env.name(), sealed.cipher(), sealed.masterKeyId(), secret.tail(),
                LocalDateTime.now().plusYears(1));
        return new App(appId, appKey, enterpriseId, env, sourceSystem, secret.reveal());
    }

    /** 放上或者改掉一家企业的板块状态。 */
    void status(long enterpriseId, String status) {
        own(enterpriseId);
        int updated = admin.update("UPDATE enterprise_downstream_status SET status = ?, "
                + "status_version = status_version + 1, status_changed_at = NOW(3), updated_at = NOW(3) "
                + "WHERE enterprise_id = ?", status, enterpriseId);
        if (updated == 0) {
            admin.update("INSERT INTO enterprise_downstream_status (enterprise_id, status, status_version, "
                    + "status_changed_at, paused_by, exit_requested_at, cooling_off_ends_at, created_at, updated_at) "
                    + "VALUES (?, ?, 1, NOW(3), NULL, NULL, NULL, NOW(3), NOW(3))", enterpriseId, status);
        }
    }

    /** 运营给一家企业单独定的每分钟调用上限。 */
    void ratePerMinute(long enterpriseId, int ratePerMinute) {
        own(enterpriseId);
        admin.update("DELETE FROM enterprise_ingest_quota WHERE enterprise_id = ?", enterpriseId);
        admin.update("INSERT INTO enterprise_ingest_quota (enterprise_id, rate_per_minute, batch_max_rows, "
                + "quota_version, created_at, updated_at) VALUES (?, ?, NULL, 1, NOW(3), NOW(3))", enterpriseId,
                ratePerMinute);
    }

    /**
     * 直接往粒度切换表里放一行（迁移账号）。
     *
     * @param status PENDING、ACTIVE 或 CANCELLED
     */
    void grainSwitch(App app, String fromGrain, String toGrain, LocalDate effectiveDate, String status) {
        long switchId = app.enterpriseId() * 1000 + 800 + sequence.incrementAndGet();
        admin.update("INSERT INTO upload_grain_switch (switch_id, enterprise_id, env, source_system, from_grain, "
                + "to_grain, effective_date, status, pending_marker, submitted_by, submitted_by_name, submitted_at, "
                + "cancelled_by, cancelled_by_name, cancelled_at, activated_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, '集成测试', NOW(3), NULL, NULL, NULL, NULL, NOW(3))",
                switchId, app.enterpriseId(), app.env().name(), app.sourceSystem(), fromGrain, toGrain,
                effectiveDate, status, "PENDING".equals(status) ? 1 : null);
    }

    /**
     * 直接往规则版本表里放一个已保存的版本（管理员账号）。条件写成库里存的 JSON。
     *
     * @param status      PENDING、ACTIVE 或 RETIRED
     * @param effectiveAt 生效时间（东八区）。待生效的要填明天以后：业务后台到期生效的任务读的也是这张表
     */
    void ruleVersion(long enterpriseId, String dataType, int versionNo, String status, LocalDateTime effectiveAt,
            String conditionsJson, int conditionCount) {
        own(enterpriseId);
        long versionId = enterpriseId * 1000 + 900 + sequence.incrementAndGet();
        admin.update("INSERT INTO upload_rule_version (version_id, enterprise_id, data_type, version_no, status, "
                + "open_marker, conditions, condition_count, content_digest, trial_digest, trialed_at, "
                + "rollback_of_version_no, change_summary, change_note, effective_at, edited_by, edited_by_name, "
                + "edited_by_role, edited_at, activated_at, retired_at, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), NULL, '集成测试', NULL, ?, 1, '集成测试', 'DN_ADMIN', "
                + "NOW(3), NULL, NULL, NOW(3), NOW(3))",
                versionId, enterpriseId, dataType, versionNo, status, "PENDING".equals(status) ? 1 : null,
                conditionsJson, conditionCount, "0".repeat(64), "0".repeat(64), effectiveAt);
    }

    /** 放一个从来没有保存过的草稿：没有版本号，没有生效时间。 */
    void draft(long enterpriseId, String dataType, String conditionsJson, int conditionCount) {
        own(enterpriseId);
        long versionId = enterpriseId * 1000 + 900 + sequence.incrementAndGet();
        admin.update("INSERT INTO upload_rule_version (version_id, enterprise_id, data_type, version_no, status, "
                + "open_marker, conditions, condition_count, content_digest, trial_digest, trialed_at, "
                + "rollback_of_version_no, change_summary, change_note, effective_at, edited_by, edited_by_name, "
                + "edited_by_role, edited_at, activated_at, retired_at, created_at, updated_at) "
                + "VALUES (?, ?, ?, NULL, 'DRAFT', 1, ?, ?, ?, NULL, NULL, NULL, NULL, NULL, NULL, 1, '集成测试', "
                + "'DN_ADMIN', NOW(3), NULL, NULL, NOW(3), NOW(3))",
                versionId, enterpriseId, dataType, conditionsJson, conditionCount, "0".repeat(64));
    }

    /** 删掉这个测试这一段企业的行，返回删了多少行。别的企业的行不碰。 */
    int deleteOwnRows() {
        int deleted = 0;
        for (String table : TABLES) {
            deleted += admin.update("DELETE FROM " + table + " WHERE enterprise_id BETWEEN ? AND ? LIMIT 1000",
                    FIRST, LAST);
        }
        return deleted;
    }

    /** 这一段企业现在在这几张表里一共还有多少行。 */
    int ownRows() {
        int rows = 0;
        for (String table : TABLES) {
            rows += admin.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE enterprise_id BETWEEN ? AND ?",
                    Integer.class, FIRST, LAST);
        }
        return rows;
    }

    /** 这个测试的前缀下现在有哪些键。 */
    List<String> redisKeys() {
        List<String> keys = new ArrayList<>();
        String cursor = "0";
        do {
            List<?> reply = (List<?>) redis.command("SCAN", cursor, "MATCH", redisPrefix + "*", "COUNT", "500");
            cursor = text(reply.get(0));
            for (Object key : (List<?>) reply.get(1)) {
                keys.add(text(key));
            }
        } while (!"0".equals(cursor));
        return keys;
    }

    private static String text(Object value) {
        return value instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8) : String.valueOf(value);
    }

    @Override
    public void close() {
        try {
            deleteOwnRows();
        } finally {
            dataSource.close();
            try {
                for (String key : redisKeys()) {
                    redis.command("DEL", key);
                }
            } finally {
                redis.close();
                try {
                    mqClient.close();
                } finally {
                    for (String topic : topics()) {
                        mq.deleteTopic(topic);
                    }
                    for (String group : mq.groups()) {
                        if (group.equals(callLogGroup())) {
                            mq.deleteGroup(group);
                        }
                    }
                    mq.close();
                }
            }
        }
    }
}
