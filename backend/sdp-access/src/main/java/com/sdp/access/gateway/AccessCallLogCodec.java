package com.sdp.access.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 调用记录在消息队列里的写法：一条消息装一批记录。网关发、数据处理服务收，两边都用这一个类，写法不会对不上。
 *
 * <p>消息体是 JSON：{"v":1,"records":[{…}]}。以后要加字段就加，读的一方不认识的字段直接跳过；
 * 要改已有字段的含义就把 v 加 1，读的一方遇到不认识的版本整条拒收。
 */
public final class AccessCallLogCodec {

    private static final int VERSION = 1;
    private static final ObjectMapper JSON = new ObjectMapper();

    private AccessCallLogCodec() {
    }

    public static byte[] encode(List<AccessCallRecord> records) {
        ObjectNode root = JSON.createObjectNode();
        root.put("v", VERSION);
        ArrayNode array = root.putArray("records");
        for (AccessCallRecord record : records) {
            ObjectNode node = array.addObject();
            node.put("callId", record.callId());
            node.put("enterpriseId", record.enterpriseId());
            node.put("env", record.env().name());
            node.put("appId", record.appId());
            node.put("sourceSystem", record.sourceSystem());
            node.put("calledAt", record.calledAt().toString());
            node.put("api", record.api());
            node.put("batchNo", record.batchNo());
            node.put("rowCount", record.rowCount());
            node.put("httpStatus", record.httpStatus());
            node.put("resultCode", record.resultCode());
            node.put("resultMessage", record.resultMessage());
            ArrayNode hints = node.putArray("hintCodes");
            record.hintCodes().forEach(hints::add);
            node.put("durationMs", record.durationMs());
            node.put("requestId", record.requestId());
        }
        try {
            return JSON.writeValueAsBytes(root);
        } catch (IOException e) {
            throw new IllegalStateException("调用记录写不成 JSON", e);
        }
    }

    /**
     * @throws IllegalArgumentException 消息体读不懂（不是这个类写出来的，或者版本不认识）
     */
    public static List<AccessCallRecord> decode(byte[] body) {
        try {
            JsonNode root = JSON.readTree(body);
            if (root == null || root.path("v").asInt(-1) != VERSION || !root.path("records").isArray()) {
                throw new IllegalArgumentException("不认识的调用记录消息（版本 " + (root == null ? "无" : root.path("v")) + "）");
            }
            List<AccessCallRecord> records = new ArrayList<>();
            for (JsonNode node : root.path("records")) {
                List<String> hints = new ArrayList<>();
                node.path("hintCodes").forEach(hint -> hints.add(hint.asText()));
                records.add(new AccessCallRecord(required(node, "callId").asLong(),
                        required(node, "enterpriseId").asLong(), AccessEnv.valueOf(required(node, "env").asText()),
                        required(node, "appId").asLong(), text(node, "sourceSystem"),
                        LocalDateTime.parse(required(node, "calledAt").asText()), text(node, "api"),
                        text(node, "batchNo"), node.hasNonNull("rowCount") ? node.get("rowCount").asInt() : null,
                        required(node, "httpStatus").asInt(), required(node, "resultCode").asInt(),
                        text(node, "resultMessage"), hints, node.path("durationMs").asInt(0),
                        text(node, "requestId")));
            }
            return records;
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException known && known.getMessage() != null
                    && known.getMessage().startsWith("不认识的调用记录消息")) {
                throw known;
            }
            throw new IllegalArgumentException("调用记录消息读不懂：" + e.getMessage(), e);
        }
    }

    private static JsonNode required(JsonNode node, String field) {
        if (!node.hasNonNull(field)) {
            throw new IllegalArgumentException("缺字段 " + field);
        }
        return node.get(field);
    }

    private static String text(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.get(field).asText() : null;
    }
}
