package com.sdp.common.mq;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 到名称服务或消息服务的一条连接，按 RocketMQ 的 remoting 协议一问一答。一条连接同一时刻只给一个线程用。
 *
 * <p>一帧 = 4 字节总长 + 4 字节头长（最高字节是头的编码方式，0 是 JSON）+ JSON 头 + 体。
 * 对方主动发来的通知（不是应答）一律丢掉：这里只发请求，不处理对方的请求。
 */
public final class RemotingChannel implements Closeable {

    /** 名称服务的路由 JSON 是 fastjson 写的，键可能不带引号。 */
    static final ObjectMapper JSON = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES).build();

    private static final int CLIENT_VERSION = 453;
    private static final int RESPONSE_FLAG = 1;
    private static final int HEADER_LENGTH_MASK = 0xFFFFFF;
    /** 一帧的上限，防止对方发来的长度把内存撑爆。弹出式消费一次最多 32 条、每条最多 4 MB。 */
    private static final int MAX_FRAME_BYTES = 160 * 1024 * 1024;

    private final String address;
    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private int opaque;
    private volatile long lastUsedNanos = System.nanoTime();

    private RemotingChannel(String address, Socket socket) throws IOException {
        this.address = address;
        this.socket = socket;
        this.in = new DataInputStream(socket.getInputStream());
        this.out = socket.getOutputStream();
    }

    /** 连上去。address 是“主机:端口”。 */
    public static RemotingChannel connect(String address, int connectTimeoutMillis) throws IOException {
        int colon = address.lastIndexOf(':');
        if (colon <= 0) {
            throw new IOException("地址要写成 主机:端口：" + address);
        }
        Socket socket = new Socket();
        try {
            socket.setTcpNoDelay(true);
            socket.setKeepAlive(true);
            socket.connect(new InetSocketAddress(address.substring(0, colon),
                    Integer.parseInt(address.substring(colon + 1))), connectTimeoutMillis);
            return new RemotingChannel(address, socket);
        } catch (IOException | RuntimeException e) {
            socket.close();
            throw e instanceof IOException io ? io : new IOException("连不上 " + address, e);
        }
    }

    public String address() {
        return address;
    }

    /** 上一次用完到现在多少毫秒。 */
    public long idleMillis() {
        return (System.nanoTime() - lastUsedNanos) / 1_000_000;
    }

    /**
     * 发一个请求，等它的应答。出了输入输出错误这条连接就不能再用，调用方要把它关掉。
     *
     * @param code          请求码
     * @param fields        请求头里的字段，可以为 null
     * @param body          请求体，可以为 null
     * @param timeoutMillis 等应答最多多久
     */
    public RemotingReply call(int code, Map<String, String> fields, byte[] body, int timeoutMillis)
            throws IOException {
        int id = ++opaque;
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("code", code);
        header.put("language", "JAVA");
        header.put("version", CLIENT_VERSION);
        header.put("opaque", id);
        header.put("flag", 0);
        header.put("serializeTypeCurrentRPC", "JSON");
        if (fields != null) {
            header.put("extFields", fields);
        }
        byte[] headerBytes = JSON.writeValueAsBytes(header);
        int bodyLength = body == null ? 0 : body.length;
        ByteBuffer frame = ByteBuffer.allocate(8 + headerBytes.length + bodyLength);
        frame.putInt(4 + headerBytes.length + bodyLength);
        frame.putInt(headerBytes.length);
        frame.put(headerBytes);
        if (bodyLength > 0) {
            frame.put(body);
        }
        socket.setSoTimeout(timeoutMillis);
        out.write(frame.array());
        out.flush();
        while (true) {
            int total = in.readInt();
            if (total < 4 || total > MAX_FRAME_BYTES) {
                throw new IOException("应答的长度不对：" + total);
            }
            int headerLength = in.readInt() & HEADER_LENGTH_MASK;
            if (headerLength > total - 4) {
                throw new IOException("应答头的长度不对：" + headerLength);
            }
            byte[] replyHeader = new byte[headerLength];
            in.readFully(replyHeader);
            byte[] replyBody = new byte[total - 4 - headerLength];
            in.readFully(replyBody);
            JsonNode node = JSON.readTree(replyHeader);
            boolean isResponse = (node.path("flag").asInt() & RESPONSE_FLAG) != 0;
            if (!isResponse || node.path("opaque").asInt() != id) {
                continue;
            }
            Map<String, String> replyFields = new LinkedHashMap<>();
            node.path("extFields").fields()
                    .forEachRemaining(entry -> replyFields.put(entry.getKey(), entry.getValue().asText()));
            lastUsedNanos = System.nanoTime();
            return new RemotingReply(node.path("code").asInt(), node.path("remark").asText(null), replyFields,
                    replyBody);
        }
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // 关不掉也没有别的办法
        }
    }
}
