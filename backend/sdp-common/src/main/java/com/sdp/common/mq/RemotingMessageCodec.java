package com.sdp.common.mq;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * 消息在线上和存储里的编码：属性串、消息体的压缩、取回来的消息的解码。写法和 RocketMQ 官方客户端一致，
 * 以后换成官方客户端，两边发的消息互相读得了。
 */
final class RemotingMessageCodec {

    static final char NAME_VALUE_SEPARATOR = '\u0001';
    static final char PROPERTY_SEPARATOR = '\u0002';

    /** 消息体超过这么多字节就压缩（和官方客户端的默认值一样）。 */
    static final int COMPRESS_OVER_BYTES = 4096;
    static final int COMPRESSED_FLAG = 0x1;

    private static final int BORN_HOST_V6_FLAG = 0x1 << 4;
    private static final int STORE_HOST_V6_FLAG = 0x1 << 5;
    private static final int COMPRESSION_TYPE_SHIFT = 8;
    private static final int COMPRESSION_TYPE_MASK = 0x7;
    private static final int COMPRESSION_ZLIB = 3;
    private static final int MAGIC_V2 = -626843477;
    private static final int COMPRESS_LEVEL = 5;
    private static final int BUFFER_BYTES = 8192;

    private RemotingMessageCodec() {
    }

    /** 取回来的一条消息里这里用得到的部分。 */
    record Decoded(String topic, int queueId, long queueOffset, int reconsumeTimes, byte[] body,
                   Map<String, String> properties) {
    }

    static String encodeProperties(Map<String, String> properties) {
        StringBuilder text = new StringBuilder();
        properties.forEach((name, value) -> {
            if (hasSeparator(name) || hasSeparator(value)) {
                throw new IllegalArgumentException("消息属性里不能有控制字符：" + name);
            }
            text.append(name).append(NAME_VALUE_SEPARATOR).append(value).append(PROPERTY_SEPARATOR);
        });
        return text.toString();
    }

    static Map<String, String> decodeProperties(String text) {
        Map<String, String> properties = new LinkedHashMap<>();
        int start = 0;
        while (start < text.length()) {
            int end = text.indexOf(PROPERTY_SEPARATOR, start);
            if (end < 0) {
                end = text.length();
            }
            int split = text.indexOf(NAME_VALUE_SEPARATOR, start);
            if (split > start && split < end) {
                properties.put(text.substring(start, split), text.substring(split + 1, end));
            }
            start = end + 1;
        }
        return properties;
    }

    static byte[] compress(byte[] body) {
        Deflater deflater = new Deflater(COMPRESS_LEVEL);
        try {
            deflater.setInput(body);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(BUFFER_BYTES, body.length / 4));
            byte[] buffer = new byte[BUFFER_BYTES];
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer));
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    static byte[] uncompress(byte[] compressed) {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(compressed);
            ByteArrayOutputStream out = new ByteArrayOutputStream(compressed.length * 4);
            byte[] buffer = new byte[BUFFER_BYTES];
            while (!inflater.finished()) {
                int n = inflater.inflate(buffer);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    throw new MqException("消息体解压不了：数据不完整");
                }
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new MqException("消息体解压不了", e);
        } finally {
            inflater.end();
        }
    }

    /** 把一次取回来的应答体拆成一条条消息。 */
    static List<Decoded> decodeAll(byte[] bytes) {
        List<Decoded> messages = new ArrayList<>();
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        while (buffer.remaining() > 8) {
            int start = buffer.position();
            int totalSize = buffer.getInt();
            if (totalSize <= 0 || totalSize > buffer.remaining() + 4) {
                throw new MqException("取回来的消息长度不对：" + totalSize);
            }
            int magic = buffer.getInt();
            buffer.getInt();
            int queueId = buffer.getInt();
            buffer.getInt();
            long queueOffset = buffer.getLong();
            buffer.getLong();
            int sysFlag = buffer.getInt();
            buffer.getLong();
            buffer.position(buffer.position() + ((sysFlag & BORN_HOST_V6_FLAG) != 0 ? 20 : 8));
            buffer.getLong();
            buffer.position(buffer.position() + ((sysFlag & STORE_HOST_V6_FLAG) != 0 ? 20 : 8));
            int reconsumeTimes = buffer.getInt();
            buffer.getLong();
            byte[] body = new byte[buffer.getInt()];
            buffer.get(body);
            if ((sysFlag & COMPRESSED_FLAG) != 0) {
                int type = (sysFlag >> COMPRESSION_TYPE_SHIFT) & COMPRESSION_TYPE_MASK;
                if (type != 0 && type != COMPRESSION_ZLIB) {
                    throw new MqException("消息体的压缩方式这里解不了：" + type);
                }
                body = uncompress(body);
            }
            int topicLength = magic == MAGIC_V2 ? buffer.getShort() : buffer.get() & 0xFF;
            byte[] topic = new byte[topicLength];
            buffer.get(topic);
            byte[] properties = new byte[buffer.getShort() & 0xFFFF];
            buffer.get(properties);
            buffer.position(start + totalSize);
            messages.add(new Decoded(new String(topic, StandardCharsets.UTF_8), queueId, queueOffset, reconsumeTimes,
                    body, decodeProperties(new String(properties, StandardCharsets.UTF_8))));
        }
        return messages;
    }

    private static boolean hasSeparator(String text) {
        return text == null || text.indexOf(NAME_VALUE_SEPARATOR) >= 0 || text.indexOf(PROPERTY_SEPARATOR) >= 0;
    }
}
