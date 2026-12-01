package com.sdp.app.gateway.pipeline;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 开放接入网关的配置（sdp.gateway.*）。各项的含义和环境变量见 backend/README.md“开放接入网关”。
 */
@ConfigurationProperties(prefix = "sdp.gateway")
public class GatewayProperties {

    private final Redis redis = new Redis();
    private final Idempotency idempotency = new Idempotency();
    private final Ingest ingest = new Ingest();
    private final CallLog callLog = new CallLog();

    /**
     * 沙箱环境的域名（不带端口）。请求的 Host 在这里面就是打到沙箱地址上的，否则是打到正式地址上的；
     * 应用的环境和地址的环境对不上报 1001。不配的话这个网关只有一个地址，两种环境的应用都收，不做这项核对。
     */
    private List<String> sandboxHosts = new ArrayList<>();

    /**
     * 网关前面的反向代理的地址（单个地址或网段）。直接连过来的对端在这里面时，来源地址才从 X-Forwarded-For 里取；
     * 不配就只认直接连过来的对端地址。
     */
    private List<String> trustedProxies = new ArrayList<>();

    /** 本地缓存里的应用，隔多久去库里核对一次版本号。停用、轮换、改白名单最迟这么久生效。 */
    private Duration credentialCheckInterval = Duration.ofSeconds(5);

    /** 企业的板块状态和限流配额在本地缓存多久。暂停、恢复、改配额最迟这么久生效。 */
    private Duration enterpriseCacheTtl = Duration.ofSeconds(5);

    /** 不收数据的接口，请求体最多多少字节。 */
    private long defaultMaxBodyBytes = 64 * 1024;

    /** 限流的令牌桶最多攒几秒的量。1 就是不许突发超过每秒的额度。 */
    private int rateBurstSeconds = 1;

    /**
     * 网关已经给出拒绝的应答（例如请求体超限）以后，对方还没发完的请求体最多再收多少字节就不收了、直接断开。
     * 收完再断，对方才读得到那个应答；所以要比“单次批量上限（大小）”大一些。
     */
    private long maxSwallowBytes = 8L * 1024 * 1024;

    /** 用过的随机串除了保留“两倍的时间戳允许偏差”，再多保留多久。 */
    private Duration nonceExtraTtl = Duration.ofMinutes(1);

    public Redis getRedis() {
        return redis;
    }

    public Idempotency getIdempotency() {
        return idempotency;
    }

    public Ingest getIngest() {
        return ingest;
    }

    public CallLog getCallLog() {
        return callLog;
    }

    public List<String> getSandboxHosts() {
        return sandboxHosts;
    }

    public void setSandboxHosts(List<String> sandboxHosts) {
        this.sandboxHosts = sandboxHosts;
    }

    public List<String> getTrustedProxies() {
        return trustedProxies;
    }

    public void setTrustedProxies(List<String> trustedProxies) {
        this.trustedProxies = trustedProxies;
    }

    public Duration getCredentialCheckInterval() {
        return credentialCheckInterval;
    }

    public void setCredentialCheckInterval(Duration credentialCheckInterval) {
        this.credentialCheckInterval = credentialCheckInterval;
    }

    public Duration getEnterpriseCacheTtl() {
        return enterpriseCacheTtl;
    }

    public void setEnterpriseCacheTtl(Duration enterpriseCacheTtl) {
        this.enterpriseCacheTtl = enterpriseCacheTtl;
    }

    public long getDefaultMaxBodyBytes() {
        return defaultMaxBodyBytes;
    }

    public void setDefaultMaxBodyBytes(long defaultMaxBodyBytes) {
        this.defaultMaxBodyBytes = defaultMaxBodyBytes;
    }

    public int getRateBurstSeconds() {
        return rateBurstSeconds;
    }

    public void setRateBurstSeconds(int rateBurstSeconds) {
        this.rateBurstSeconds = rateBurstSeconds;
    }

    public long getMaxSwallowBytes() {
        return maxSwallowBytes;
    }

    public void setMaxSwallowBytes(long maxSwallowBytes) {
        this.maxSwallowBytes = maxSwallowBytes;
    }

    public Duration getNonceExtraTtl() {
        return nonceExtraTtl;
    }

    public void setNonceExtraTtl(Duration nonceExtraTtl) {
        this.nonceExtraTtl = nonceExtraTtl;
    }

    /** Redis：随机串、幂等键、限流都放在这里。 */
    public static class Redis {

        /** 主机:端口。 */
        private String address = "127.0.0.1:6379";
        private String password;
        private int database;
        private Duration connectTimeout = Duration.ofSeconds(1);
        private Duration commandTimeout = Duration.ofSeconds(1);
        private int maxConnections = 32;
        /** 所有键的前缀。集成测试换成 it:gw: 开头的。 */
        private String keyPrefix = "gw:";

        public String getAddress() {
            return address;
        }

        public void setAddress(String address) {
            this.address = address;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public int getDatabase() {
            return database;
        }

        public void setDatabase(int database) {
            this.database = database;
        }

        public Duration getConnectTimeout() {
            return connectTimeout;
        }

        public void setConnectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
        }

        public Duration getCommandTimeout() {
            return commandTimeout;
        }

        public void setCommandTimeout(Duration commandTimeout) {
            this.commandTimeout = commandTimeout;
        }

        public int getMaxConnections() {
            return maxConnections;
        }

        public void setMaxConnections(int maxConnections) {
            this.maxConnections = maxConnections;
        }

        public String getKeyPrefix() {
            return keyPrefix;
        }

        public void setKeyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }
    }

    /** 幂等键。 */
    public static class Idempotency {

        /** 第一次受理的响应保留多久。这段时间里同一个键再来，原样返回它。 */
        private Duration retention = Duration.ofHours(24);

        /** 一个键正在处理的标记最多留多久（网关在处理中途挂了，过这么久这个键才能再用）。 */
        private Duration inFlightTtl = Duration.ofSeconds(60);

        public Duration getRetention() {
            return retention;
        }

        public void setRetention(Duration retention) {
            this.retention = retention;
        }

        public Duration getInFlightTtl() {
            return inFlightTtl;
        }

        public void setInFlightTtl(Duration inFlightTtl) {
            this.inFlightTtl = inFlightTtl;
        }
    }

    /** 受理后写消息队列。 */
    public static class Ingest {

        /** 正式环境的数据进这个主题。 */
        private String topic = "SDP_INGEST";

        /** 沙箱环境的数据进这个主题。两个名字不许一样。 */
        private String sandboxTopic = "SDP_INGEST_SANDBOX";

        public String getTopic() {
            return topic;
        }

        public void setTopic(String topic) {
            this.topic = topic;
        }

        public String getSandboxTopic() {
            return sandboxTopic;
        }

        public void setSandboxTopic(String sandboxTopic) {
            this.sandboxTopic = sandboxTopic;
        }
    }

    /** 调用日志：网关不写库，攒批发到消息队列，由数据处理服务落库。 */
    public static class CallLog {

        /** 调用日志进这个主题（正式、沙箱共用，每条记录里带环境）。 */
        private String topic = "SDP_ACCESS_CALL_LOG";

        /** 内存里最多攒多少条等着发。满了新的直接丢并计数，不拖慢受理。 */
        private int queueCapacity = 10_000;

        /** 一条消息最多装多少条调用记录。 */
        private int batchSize = 200;

        /** 攒不满一批时，最多等多久也发出去。 */
        private Duration flushInterval = Duration.ofSeconds(1);

        /** 没通过验签的调用，每个应用每分钟最多记多少条日志（防止拿别人的应用标识刷日志）。 */
        private int maxUnverifiedPerMinute = 60;

        public String getTopic() {
            return topic;
        }

        public void setTopic(String topic) {
            this.topic = topic;
        }

        public int getQueueCapacity() {
            return queueCapacity;
        }

        public void setQueueCapacity(int queueCapacity) {
            this.queueCapacity = queueCapacity;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public Duration getFlushInterval() {
            return flushInterval;
        }

        public void setFlushInterval(Duration flushInterval) {
            this.flushInterval = flushInterval;
        }

        public int getMaxUnverifiedPerMinute() {
            return maxUnverifiedPerMinute;
        }

        public void setMaxUnverifiedPerMinute(int maxUnverifiedPerMinute) {
            this.maxUnverifiedPerMinute = maxUnverifiedPerMinute;
        }
    }
}
