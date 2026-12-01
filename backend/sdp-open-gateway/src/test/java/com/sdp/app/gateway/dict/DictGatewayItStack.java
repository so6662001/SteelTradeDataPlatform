package com.sdp.app.gateway.dict;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessKeyGenerator;
import com.sdp.access.AccessSecretPlain;
import com.sdp.access.AccessSecretVault;
import com.sdp.access.AccessSecretVault.Sealed;
import com.sdp.access.gateway.AccessSignature;
import com.sdp.app.gateway.redis.RedisClient;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.crypto.LocalMasterKeyPort;
import com.sdp.common.mq.MqDelivery;
import com.sdp.common.mq.RemotingMqClient;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.mq.ItMq;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * “字典下发”的网关集成测试用到的外部东西，都带这条线（6A，T-M1-06）自己的记号，开始时建、结束时删干净：
 * <ul>
 *   <li>TiDB 正式表里企业 9626600 至 9626699 的行（接入应用、密钥、板块状态、限流配额），用迁移账号写。
 *       字典读的 23 张主数据表一行都不写：被测的网关用它自己的只读账号读测试环境里现有的字典；</li>
 *   <li>Redis 里 it:dic:gw:本次运行的后缀: 下面的键（网关自己的键和字典缓存的键都在这个前缀下），按前缀逐个删，不清库；</li>
 *   <li>RocketMQ 的三个 IT_DIC_GW_本次运行的后缀_ 开头的主题和 GID_IT_DIC_GW_本次运行的后缀_ 开头的消费组。
 *       后缀每次运行都不一样：刚删掉的主题马上用同一个名字再建，消息服务有时还没清干净。</li>
 * </ul>
 * 不用 6C 线的 GatewayItStack：它的企业标识段、键前缀、主题名是 6C 线的。
 */
final class DictGatewayItStack implements AutoCloseable {

    static final long FIRST = 9_626_600L;
    static final long LAST = 9_626_699L;
    static final String REDIS_PREFIX = "it:dic:gw:";
    static final String TOPIC_PREFIX = "IT_DIC_GW_";
    static final String GROUP_PREFIX = "GID_IT_DIC_GW_";

    private static final String[] TABLES = {"access_app_secret", "access_app", "enterprise_ingest_quota",
        "enterprise_downstream_status"};

    /** 本次运行的后缀：八位大写字母和数字。 */
    private final String run = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
    private final String redisPrefix = REDIS_PREFIX + run.toLowerCase(Locale.ROOT) + ":";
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

        /** 四个签名用的请求头。查字典没有请求体。 */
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

    DictGatewayItStack() {
        SdpTestEnv env = SdpTestEnv.get();
        env.requireUp();
        this.redis = new RedisClient(env.host() + ":" + env.value("REDIS_PORT"), env.value("REDIS_PASSWORD"), 0,
                Duration.ofSeconds(2), Duration.ofSeconds(2), 4);
        this.mq = ItMq.connect();
        for (String topic : topics()) {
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
        dataSource.setPoolName("it-dic-gw-admin");
        dataSource.addDataSourceProperty("characterEncoding", "UTF-8");
        dataSource.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        dataSource.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        this.admin = new JdbcTemplate(dataSource);
        deleteOwnRows();
    }

    String ingestTopic() {
        return TOPIC_PREFIX + run + "_INGEST";
    }

    String sandboxTopic() {
        return TOPIC_PREFIX + run + "_INGEST_SBX";
    }

    String callLogTopic() {
        return TOPIC_PREFIX + run + "_CALL_LOG";
    }

    List<String> topics() {
        return List.of(ingestTopic(), sandboxTopic(), callLogTopic());
    }

    String group(String suffix) {
        return GROUP_PREFIX + run + "_" + suffix;
    }

    /** 网关自己的键（验签、限流）的前缀。 */
    String redisPrefix() {
        return redisPrefix;
    }

    /** 字典缓存的键的前缀，在这个测试的前缀下面。 */
    String dictRedisPrefix() {
        return redisPrefix + "dict:";
    }

    /** 迁移账号的连接：只用来放、删这个测试自己的行，和独立地读一遍字典当对照。 */
    JdbcTemplate admin() {
        return admin;
    }

    DataSource adminDataSource() {
        return dataSource;
    }

    /** 把被测的网关指到这些东西上。 */
    void register(DynamicPropertyRegistry registry) {
        SdpTestEnv env = SdpTestEnv.get();
        registry.add("sdp.gateway.redis.address", () -> env.host() + ":" + env.value("REDIS_PORT"));
        registry.add("sdp.gateway.redis.password", () -> env.value("REDIS_PASSWORD"));
        registry.add("sdp.gateway.redis.key-prefix", this::redisPrefix);
        registry.add("sdp.masterdata.dict.redis.address", () -> env.host() + ":" + env.value("REDIS_PORT"));
        registry.add("sdp.masterdata.dict.redis.password", () -> env.value("REDIS_PASSWORD"));
        registry.add("sdp.masterdata.dict.redis.key-prefix", this::dictRedisPrefix);
        registry.add("sdp.mq.name-server", ItMq::nameServerAddress);
        registry.add("sdp.gateway.ingest.topic", this::ingestTopic);
        registry.add("sdp.gateway.ingest.sandbox-topic", this::sandboxTopic);
        registry.add("sdp.gateway.call-log.topic", this::callLogTopic);
    }

    private static void own(long enterpriseId) {
        if (enterpriseId < FIRST || enterpriseId > LAST) {
            throw new IllegalArgumentException("企业 " + enterpriseId + " 不在这个测试的范围 " + FIRST + " 至 " + LAST);
        }
    }

    /** 建一个启用的应用和一把现行的密钥（有效期一年）。 */
    App app(long enterpriseId, AccessEnv env) {
        own(enterpriseId);
        long n = sequence.incrementAndGet();
        long appId = enterpriseId * 1000 + n;
        long secretId = enterpriseId * 1000 + 500 + n;
        String appKey = generator.newAppKey(env);
        String sourceSystem = "ERP-DIC-" + n;
        AccessSecretPlain secret = generator.newSecret(env);
        Sealed sealed = vault.seal(enterpriseId, secretId, 1, secret);
        LocalDateTime now = LocalDateTime.now();
        admin.update("INSERT INTO access_app (app_id, enterprise_id, env, app_key, app_name, source_system, "
                + "source_system_name, status, ip_whitelist_enabled, ip_whitelist, rotation_ends_at, disabled_by, "
                + "app_version, created_by, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, '字典下发集成测试的应用', ?, '测试系统', 'ENABLED', 0, '', NULL, NULL, 1, 1, ?, ?)",
                appId, enterpriseId, env.name(), appKey, sourceSystem, now, now);
        admin.update("INSERT INTO access_app_secret (secret_id, app_id, enterprise_id, env, secret_seq, status, "
                + "secret_cipher, master_key_id, secret_tail, expires_at, retire_at, retired_at, created_by, "
                + "created_at, updated_at) VALUES (?, ?, ?, ?, 1, 'ACTIVE', ?, ?, ?, ?, NULL, NULL, 1, NOW(3), NOW(3))",
                secretId, appId, enterpriseId, env.name(), sealed.cipher(), sealed.masterKeyId(), secret.tail(),
                now.plusYears(1));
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
     * 从一个主题里取消息，等到 waitFor 为止。取到的都提交。
     */
    List<MqDelivery> take(String topic, String groupSuffix, Duration waitFor) {
        List<MqDelivery> batch = mqClient.poll(topic, group(groupSuffix), 32, waitFor);
        if (!batch.isEmpty()) {
            mqClient.commit(group(groupSuffix), batch);
        }
        return batch;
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

    /** 这次运行在消息服务里还留着的主题和消费组。 */
    List<String> mqLeftovers() {
        List<String> left = new ArrayList<>();
        mq.topics().stream().filter(topic -> topic.contains(TOPIC_PREFIX + run + "_")).forEach(left::add);
        mq.groups().stream().filter(group -> group.startsWith(GROUP_PREFIX + run + "_")).forEach(left::add);
        return left;
    }

    private static String text(Object value) {
        return value instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8) : String.valueOf(value);
    }

    /** 删掉这次运行放在外面的东西：行、键、主题、消费组。可以重复调。 */
    void cleanUp() {
        deleteOwnRows();
        for (String key : redisKeys()) {
            redis.command("DEL", key);
        }
        for (String topic : topics()) {
            mq.deleteTopic(topic);
        }
        for (String group : mq.groups()) {
            if (group.startsWith(GROUP_PREFIX + run + "_")) {
                mq.deleteGroup(group);
            }
        }
    }

    @Override
    public void close() {
        try {
            mqClient.close();
        } finally {
            try {
                cleanUp();
            } finally {
                try {
                    dataSource.close();
                } finally {
                    try {
                        redis.close();
                    } finally {
                        mq.close();
                    }
                }
            }
        }
    }
}
