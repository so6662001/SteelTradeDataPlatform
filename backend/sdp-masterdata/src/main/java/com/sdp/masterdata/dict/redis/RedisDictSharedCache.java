package com.sdp.masterdata.dict.redis;

import com.sdp.masterdata.dict.DictSharedCache;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;

/**
 * 字典的共用缓存放在 Redis 里：GET 取，带有效期的 SET 存。键和值都是文字。
 *
 * <p>连接用完留着下次用，最多留 {@value #MAX_IDLE} 条：字典缓存只在版本号变了、或者实例刚启动时才来这里，
 * 一秒钟到不了几次。留着的连接可能已经被对面关了，所以在留着的连接上出错会换一条新的再试一次
 * （GET、SET 重做一遍结果一样）；新连接上还出错就抛出去，由 {@link com.sdp.masterdata.dict.DictCache} 当作这一级用不了。
 */
public class RedisDictSharedCache implements DictSharedCache, AutoCloseable {

    static final int MAX_IDLE = 2;

    private final Settings settings;
    private final Deque<RespConnection> idle = new ArrayDeque<>();
    private boolean closed;

    public RedisDictSharedCache(Settings settings) {
        this.settings = settings;
    }

    @Override
    public Optional<String> get(String key) {
        return Optional.ofNullable((String) command("GET", key));
    }

    @Override
    public void put(String key, String value, Duration ttl) {
        command("SET", key, value, "PX", Long.toString(Math.max(1, ttl.toMillis())));
    }

    /** 发一条命令。给这个类自己和测试用（测试用它清理自己写的键）。 */
    Object command(String... args) {
        RespConnection connection = borrowIdle();
        if (connection != null) {
            try {
                Object reply = connection.call(args);
                giveBack(connection);
                return reply;
            } catch (RedisReplyException e) {
                giveBack(connection);
                throw e;
            } catch (IOException e) {
                // 留着的连接多半是被对面关了，下面换一条新的
                connection.close();
            }
        }
        try {
            connection = open();
        } catch (IOException e) {
            throw new UncheckedIOException("连不上 Redis（" + settings.host() + ":" + settings.port() + "）", e);
        }
        try {
            Object reply = connection.call(args);
            giveBack(connection);
            return reply;
        } catch (RedisReplyException e) {
            giveBack(connection);
            throw e;
        } catch (IOException e) {
            connection.close();
            throw new UncheckedIOException("Redis 的命令 " + args[0] + " 没有做成", e);
        }
    }

    private RespConnection open() throws IOException {
        int timeout = (int) Math.min(Integer.MAX_VALUE, Math.max(1, settings.timeout().toMillis()));
        RespConnection connection = new RespConnection(settings.host(), settings.port(), timeout, timeout);
        try {
            if (settings.password() != null && !settings.password().isEmpty()) {
                if (settings.username() != null && !settings.username().isEmpty()) {
                    connection.call("AUTH", settings.username(), settings.password());
                } else {
                    connection.call("AUTH", settings.password());
                }
            }
            if (settings.database() != 0) {
                connection.call("SELECT", Integer.toString(settings.database()));
            }
            return connection;
        } catch (IOException | RuntimeException e) {
            connection.close();
            throw e;
        }
    }

    private synchronized RespConnection borrowIdle() {
        if (closed) {
            throw new IllegalStateException("字典的 Redis 连接已经关了");
        }
        return idle.pollFirst();
    }

    private synchronized void giveBack(RespConnection connection) {
        if (closed || idle.size() >= MAX_IDLE) {
            connection.close();
        } else {
            idle.addFirst(connection);
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        idle.forEach(RespConnection::close);
        idle.clear();
    }

    /**
     * @param username 用 ACL 账号登录时的账号；只用密码时为 null
     * @param password 密码；Redis 没有设密码时为 null
     * @param database 用第几个库，默认 0
     * @param timeout  连接和等一个回复各自最多多久
     */
    public record Settings(String host, int port, String username, String password, int database,
                           Duration timeout) {

        public Settings {
            if (host == null || host.isBlank() || port < 1 || port > 65535 || database < 0 || timeout == null
                    || timeout.isNegative() || timeout.isZero()) {
                throw new IllegalArgumentException("字典的 Redis 配置不对");
            }
        }

        /** 地址写成 主机:端口。 */
        public static Settings of(String address, String username, String password, int database,
                Duration timeout) {
            int colon = address == null ? -1 : address.lastIndexOf(':');
            if (colon < 1) {
                throw new IllegalArgumentException("字典的 Redis 地址要写成 主机:端口");
            }
            int port;
            try {
                port = Integer.parseInt(address.substring(colon + 1).trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("字典的 Redis 地址要写成 主机:端口");
            }
            return new Settings(address.substring(0, colon).trim(), port, username, password, database, timeout);
        }

        /** 密码不出现在日志和异常里。 */
        @Override
        public String toString() {
            return "Redis " + host + ":" + port + "/" + database;
        }
    }
}
