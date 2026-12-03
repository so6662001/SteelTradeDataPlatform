package com.sdp.access.price;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * “清除已上传的价格与金额”发给数据处理服务的消息（docs/dev/architecture.md 第 3.2 节：下游业务服务不直接改明细，
 * 发消息由数据处理服务去清）。
 *
 * <p>消息体是 UTF-8 的 JSON：
 * <pre>
 * {"v":1,"requestId":"…","enterpriseId":"…","range":"ALL","beforeDate":null,"requestedAt":"2026-12-03T10:00:00.000"}
 * </pre>
 * 两个标识写成字符串（雪花数超出一些语言的整数精度）。range 是 BEFORE_DATE 时 beforeDate 是 yyyy-MM-dd，清业务日期早于它的；
 * requestedAt 是东八区的时刻，清的是平台在这之前收到的数据。只清价格和金额及其口径，销量保留。
 * 消息里没有任何价格数据。同一个请求可能送到不止一次（发送方重发），执行方按 requestId 认重复。
 *
 * @param beforeDate range 是 BEFORE_DATE 时有；ALL 时为 null
 */
public record PricePurgeMessage(long requestId, long enterpriseId, PricePurgeRequest.Range range,
                                LocalDate beforeDate, LocalDateTime requestedAt) {

    /** 消息体的版本。字段有不兼容的变化时加 1。 */
    public static final int VERSION = 1;

    private static final ObjectMapper JSON = new ObjectMapper();

    public static PricePurgeMessage of(PricePurgeRequest request) {
        return new PricePurgeMessage(request.requestId(), request.enterpriseId(), request.range(),
                request.beforeDate(), request.requestedAt());
    }

    public byte[] encode() {
        ObjectNode node = JSON.createObjectNode();
        node.put("v", VERSION);
        node.put("requestId", String.valueOf(requestId));
        node.put("enterpriseId", String.valueOf(enterpriseId));
        node.put("range", range.name());
        if (beforeDate == null) {
            node.putNull("beforeDate");
        } else {
            node.put("beforeDate", beforeDate.toString());
        }
        node.put("requestedAt", requestedAt.toString());
        try {
            return JSON.writeValueAsBytes(node);
        } catch (IOException e) {
            throw new IllegalStateException("清除请求的消息写不出来", e);
        }
    }

    /**
     * @throws IllegalArgumentException 不是这个版本的消息，或者内容读不出来
     */
    public static PricePurgeMessage decode(byte[] body) {
        JsonNode node;
        try {
            node = JSON.readTree(body);
        } catch (IOException e) {
            throw new IllegalArgumentException("清除请求的消息读不出来", e);
        }
        if (node == null || node.path("v").asInt(-1) != VERSION) {
            throw new IllegalArgumentException("不认识的清除请求消息版本");
        }
        try {
            JsonNode before = node.path("beforeDate");
            return new PricePurgeMessage(Long.parseLong(node.path("requestId").asText()),
                    Long.parseLong(node.path("enterpriseId").asText()),
                    PricePurgeRequest.Range.valueOf(node.path("range").asText()),
                    before.isNull() || before.isMissingNode() ? null : LocalDate.parse(before.asText()),
                    LocalDateTime.parse(node.path("requestedAt").asText()));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("清除请求的消息读不出来", e);
        }
    }
}
