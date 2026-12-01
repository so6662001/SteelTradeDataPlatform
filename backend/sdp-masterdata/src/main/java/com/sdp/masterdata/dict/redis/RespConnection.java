package com.sdp.masterdata.dict.redis;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 到 Redis 的一条连接，只会 RESP2 协议里“发一条命令、读一个回复”这一件事。不是线程安全的，一次只给一个线程用。
 *
 * <p>为什么自己写：项目里和这台机器的 Maven 本地仓库里都没有 Redis 的客户端库，构建又只能离线。字典缓存只用
 * GET、带有效期的 SET 两条命令（加上连接时的 AUTH、SELECT），所以先用 JDK 的 Socket 做了这个最小的实现，
 * 藏在 {@link com.sdp.masterdata.dict.DictSharedCache} 后面。它不支持集群转向、哨兵、TLS、订阅；
 * 平台统一引入客户端库以后换掉 {@link RedisDictSharedCache} 一个类就行。
 */
final class RespConnection implements Closeable {

    /** 一个回复里的文字最长多少字节：比字典内容的上限大得多，只是为了不被一个坏掉的长度撑爆内存。 */
    private static final int MAX_BULK_BYTES = 64 * 1024 * 1024;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;

    RespConnection(String host, int port, int connectTimeoutMillis, int readTimeoutMillis) throws IOException {
        socket = new Socket();
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(readTimeoutMillis);
            socket.connect(new InetSocketAddress(host, port), connectTimeoutMillis);
            in = new BufferedInputStream(socket.getInputStream(), 16 * 1024);
            out = new BufferedOutputStream(socket.getOutputStream(), 16 * 1024);
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    /**
     * 发一条命令，读它的回复。
     *
     * @return 文字（简单字符串和整块的文字都按 UTF-8 还原）、Long、List，或者 null（没有这个键）
     * @throws RedisReplyException Redis 回的是错误（密码不对、内存满了）。连接本身还是好的
     * @throws IOException         连接断了、超时、回复读不懂。这条连接不能再用
     */
    Object call(String... args) throws IOException {
        out.write(('*' + Integer.toString(args.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
        for (String arg : args) {
            byte[] bytes = arg.getBytes(StandardCharsets.UTF_8);
            out.write(('$' + Integer.toString(bytes.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(bytes);
            out.write('\r');
            out.write('\n');
        }
        out.flush();
        return readReply(0);
    }

    private Object readReply(int depth) throws IOException {
        int marker = in.read();
        if (marker < 0) {
            throw new EOFException("Redis 把连接关了");
        }
        String line = readLine();
        switch (marker) {
            case '+':
                return line;
            case '-':
                throw new RedisReplyException(line);
            case ':':
                return parseLong(line);
            case '$': {
                long length = parseLong(line);
                if (length < 0) {
                    return null;
                }
                if (length > MAX_BULK_BYTES) {
                    throw new IOException("Redis 的回复太长");
                }
                byte[] bytes = in.readNBytes((int) length);
                if (bytes.length != length || in.read() != '\r' || in.read() != '\n') {
                    throw new EOFException("Redis 的回复不完整");
                }
                return new String(bytes, StandardCharsets.UTF_8);
            }
            case '*': {
                long count = parseLong(line);
                if (count < 0) {
                    return null;
                }
                if (depth > 4 || count > 1_000_000) {
                    throw new IOException("Redis 的回复读不懂");
                }
                List<Object> items = new ArrayList<>((int) Math.min(count, 1024));
                for (long i = 0; i < count; i++) {
                    items.add(readReply(depth + 1));
                }
                return items;
            }
            default:
                throw new IOException("Redis 的回复读不懂");
        }
    }

    private String readLine() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(32);
        while (true) {
            int b = in.read();
            if (b < 0) {
                throw new EOFException("Redis 的回复不完整");
            }
            if (b == '\r') {
                if (in.read() != '\n') {
                    throw new IOException("Redis 的回复读不懂");
                }
                return line.toString(StandardCharsets.UTF_8);
            }
            if (line.size() > 4096) {
                throw new IOException("Redis 的回复读不懂");
            }
            line.write(b);
        }
    }

    private static long parseLong(String text) throws IOException {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw new IOException("Redis 的回复读不懂");
        }
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException e) {
            // 关不掉也没有别的办法
        }
    }
}
