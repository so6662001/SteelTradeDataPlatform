package com.sdp.app.gateway.redis;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 最小的 Redis 客户端：一小池阻塞式连接，按 RESP 协议一问一答。只给 {@link RedisGatewayStore} 用。
 *
 * <p>为什么自己写：本机的 Maven 仓库里没有 Lettuce、Jedis，构建又规定离线，装不了。网关只用得到
 * SET、GET、DEL、EVALSHA 这几条命令，协议很简单。以后换成正式的客户端只换 {@link RedisGatewayStore} 里面。
 *
 * <p>拿到的旧连接一写就断（Redis 重启过、连接被对方关了）时换一条新的重试一次；等应答超时不重试。
 * 这里的命令重试一次都是安全的，除了“不存在才写”：见 {@link RedisGatewayStore#putIfAbsent}。
 */
public final class RedisClient implements RedisCommands, AutoCloseable {

    private static final long MAX_IDLE_MILLIS = 60_000;
    private static final int MAX_BULK_BYTES = 16 * 1024 * 1024;

    private final String host;
    private final int port;
    private final String password;
    private final int database;
    private final int connectTimeoutMillis;
    private final int commandTimeoutMillis;
    private final Semaphore permits;
    private final ConcurrentLinkedDeque<Connection> idle = new ConcurrentLinkedDeque<>();
    private volatile boolean closed;

    /**
     * @param address  主机:端口
     * @param password 密码，没有给 null 或空串
     */
    public RedisClient(String address, String password, int database, Duration connectTimeout,
            Duration commandTimeout, int maxConnections) {
        int colon = address == null ? -1 : address.lastIndexOf(':');
        if (colon <= 0) {
            throw new IllegalArgumentException("Redis 的地址要写成 主机:端口");
        }
        this.host = address.substring(0, colon);
        this.port = Integer.parseInt(address.substring(colon + 1));
        this.password = password == null || password.isEmpty() ? null : password;
        this.database = database;
        this.connectTimeoutMillis = Math.toIntExact(connectTimeout.toMillis());
        this.commandTimeoutMillis = Math.toIntExact(commandTimeout.toMillis());
        this.permits = new Semaphore(maxConnections);
    }

    /** Redis 返回的错误（以 - 开头的应答）。 */
    public static final class RedisErrorReply extends RuntimeException {

        private static final long serialVersionUID = 1L;

        RedisErrorReply(String message) {
            super(message);
        }
    }

    /**
     * 执行一条命令。应答的类型：简单串和块是 String（块为空是 null），整数是 Long，数组是 List。
     *
     * @throws RedisErrorReply       Redis 返回了错误
     * @throws GatewayStoreException 连不上、超时
     */
    @Override
    public Object command(String... args) {
        if (closed) {
            throw new GatewayStoreException("Redis 客户端已经关闭");
        }
        try {
            if (!permits.tryAcquire(commandTimeoutMillis, TimeUnit.MILLISECONDS)) {
                throw new GatewayStoreException("Redis 的连接都在用，等了 " + commandTimeoutMillis + " 毫秒没等到");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GatewayStoreException("等 Redis 连接时被打断", e);
        }
        try {
            Connection connection = idle.pollFirst();
            while (connection != null && connection.idleMillis() > MAX_IDLE_MILLIS) {
                connection.close();
                connection = idle.pollFirst();
            }
            boolean reused = connection != null;
            if (connection == null) {
                connection = open();
            }
            try {
                Object reply = connection.call(args);
                release(connection);
                return unwrap(reply);
            } catch (IOException first) {
                connection.close();
                if (!reused || first instanceof SocketTimeoutException) {
                    throw new GatewayStoreException("和 Redis 通信出错", first);
                }
            }
            connection = open();
            try {
                Object reply = connection.call(args);
                release(connection);
                return unwrap(reply);
            } catch (IOException again) {
                connection.close();
                throw new GatewayStoreException("和 Redis 通信出错", again);
            }
        } finally {
            permits.release();
        }
    }

    private static Object unwrap(Object reply) {
        if (reply instanceof RedisErrorReply error) {
            throw error;
        }
        return reply;
    }

    private void release(Connection connection) {
        if (closed) {
            connection.close();
        } else {
            idle.addFirst(connection);
        }
    }

    private Connection open() {
        Connection connection = null;
        try {
            connection = new Connection(host, port, connectTimeoutMillis, commandTimeoutMillis);
            if (password != null) {
                expectOk(connection.call("AUTH", password), "认证");
            }
            if (database != 0) {
                expectOk(connection.call("SELECT", String.valueOf(database)), "选库");
            }
            return connection;
        } catch (IOException e) {
            if (connection != null) {
                connection.close();
            }
            throw new GatewayStoreException("连不上 Redis", e);
        } catch (RuntimeException e) {
            connection.close();
            throw e;
        }
    }

    private static void expectOk(Object reply, String what) {
        if (reply instanceof RedisErrorReply) {
            // 不带上 Redis 的原话：认证失败的提示里可能有账号信息
            throw new GatewayStoreException("Redis " + what + "失败");
        }
    }

    @Override
    public void close() {
        closed = true;
        Connection connection;
        while ((connection = idle.pollFirst()) != null) {
            connection.close();
        }
    }

    /** 一条连接。同一时刻只给一个线程用。 */
    private static final class Connection {

        private final Socket socket;
        private final InputStream in;
        private final OutputStream out;
        private long lastUsedNanos = System.nanoTime();

        Connection(String host, int port, int connectTimeoutMillis, int commandTimeoutMillis) throws IOException {
            socket = new Socket();
            try {
                socket.setTcpNoDelay(true);
                socket.setKeepAlive(true);
                socket.setSoTimeout(commandTimeoutMillis);
                socket.connect(new InetSocketAddress(host, port), connectTimeoutMillis);
                in = new BufferedInputStream(socket.getInputStream());
                out = socket.getOutputStream();
            } catch (IOException e) {
                socket.close();
                throw e;
            }
        }

        long idleMillis() {
            return (System.nanoTime() - lastUsedNanos) / 1_000_000;
        }

        Object call(String... args) throws IOException {
            ByteArrayOutputStream request = new ByteArrayOutputStream(64);
            request.write(('*' + String.valueOf(args.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
            for (String arg : args) {
                byte[] bytes = arg.getBytes(StandardCharsets.UTF_8);
                request.write(('$' + String.valueOf(bytes.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
                request.write(bytes);
                request.write('\r');
                request.write('\n');
            }
            out.write(request.toByteArray());
            out.flush();
            Object reply = read();
            lastUsedNanos = System.nanoTime();
            return reply;
        }

        private Object read() throws IOException {
            int type = in.read();
            if (type < 0) {
                throw new IOException("Redis 关闭了连接");
            }
            String line = readLine();
            switch (type) {
                case '+':
                    return line;
                case '-':
                    return new RedisErrorReply(line);
                case ':':
                    return Long.parseLong(line);
                case '$': {
                    int length = Integer.parseInt(line);
                    if (length < 0) {
                        return null;
                    }
                    if (length > MAX_BULK_BYTES) {
                        throw new IOException("Redis 的应答太大：" + length);
                    }
                    byte[] bytes = in.readNBytes(length + 2);
                    if (bytes.length != length + 2) {
                        throw new IOException("Redis 的应答不完整");
                    }
                    return new String(bytes, 0, length, StandardCharsets.UTF_8);
                }
                case '*': {
                    int count = Integer.parseInt(line);
                    if (count < 0) {
                        return null;
                    }
                    List<Object> items = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        items.add(read());
                    }
                    return items;
                }
                default:
                    throw new IOException("Redis 的应答读不懂");
            }
        }

        private String readLine() throws IOException {
            ByteArrayOutputStream line = new ByteArrayOutputStream(32);
            while (true) {
                int b = in.read();
                if (b < 0) {
                    throw new IOException("Redis 关闭了连接");
                }
                if (b == '\r') {
                    if (in.read() != '\n') {
                        throw new IOException("Redis 的应答读不懂");
                    }
                    return line.toString(StandardCharsets.UTF_8);
                }
                line.write(b);
            }
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 关不掉也没有别的办法
            }
        }
    }
}
