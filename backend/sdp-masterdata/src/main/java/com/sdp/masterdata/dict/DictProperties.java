package com.sdp.masterdata.dict;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 字典接口与缓存的配置项，前缀 sdp.masterdata.dict。都是部署时定的，不是业务参数，不进参数中心。
 */
@ConfigurationProperties(prefix = "sdp.masterdata.dict")
public class DictProperties {

    private final Cache cache = new Cache();
    private final Redis redis = new Redis();

    public Cache getCache() {
        return cache;
    }

    public Redis getRedis() {
        return redis;
    }

    /** 缓存怎么用。 */
    public static class Cache {

        /**
         * 核对过版本号以后多久以内直接用进程内的那一份，不做任何读写。主数据变更在别的实例上生效以后，
         * 这个实例最迟过这么久用上新版本。配成 0 是每次查都核对。
         */
        private Duration localTrust = Duration.ofSeconds(1);

        /** 业务库核对不了版本号的时候，手里的内容上次核对成功还在这么久以内就先用着；超过了就报错。 */
        private Duration maxStale = Duration.ofSeconds(60);

        /** 共用缓存里一个版本的内容留多久。键里带版本号，旧版本到期自己消失。 */
        private Duration sharedTtl = Duration.ofHours(1);

        /** 文字超过这么多个字符的内容不往共用缓存里存，只留在进程内。 */
        private int sharedMaxChars = 4_000_000;

        /** 共用缓存出错以后歇多久再试。 */
        private Duration sharedRetryAfter = Duration.ofSeconds(5);

        public Duration getLocalTrust() {
            return localTrust;
        }

        public void setLocalTrust(Duration localTrust) {
            this.localTrust = localTrust;
        }

        public Duration getMaxStale() {
            return maxStale;
        }

        public void setMaxStale(Duration maxStale) {
            this.maxStale = maxStale;
        }

        public Duration getSharedTtl() {
            return sharedTtl;
        }

        public void setSharedTtl(Duration sharedTtl) {
            this.sharedTtl = sharedTtl;
        }

        public int getSharedMaxChars() {
            return sharedMaxChars;
        }

        public void setSharedMaxChars(int sharedMaxChars) {
            this.sharedMaxChars = sharedMaxChars;
        }

        public Duration getSharedRetryAfter() {
            return sharedRetryAfter;
        }

        public void setSharedRetryAfter(Duration sharedRetryAfter) {
            this.sharedRetryAfter = sharedRetryAfter;
        }
    }

    /** 共用缓存用的 Redis。 */
    public static class Redis {

        /** 地址，写成 主机:端口。不配就没有共用缓存这一级：每个实例各自读库装配，结果是对的，只是多读几次库。 */
        private String address = "";

        /** 用 ACL 账号登录时的账号；只用密码时不配。 */
        private String username = "";

        private String password = "";

        /** 用第几个库。 */
        private int database = 0;

        /** 连接和等一个回复各自最多多久。 */
        private Duration timeout = Duration.ofMillis(500);

        /** 键的前缀。同一个 Redis 给几套环境用的时候靠它分开。 */
        private String keyPrefix = "sdp:dict:";

        public String getAddress() {
            return address;
        }

        public void setAddress(String address) {
            this.address = address;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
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

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }

        public String getKeyPrefix() {
            return keyPrefix;
        }

        public void setKeyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }
    }
}
