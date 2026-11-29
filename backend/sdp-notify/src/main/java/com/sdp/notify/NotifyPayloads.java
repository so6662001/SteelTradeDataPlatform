package com.sdp.notify;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 发件箱、发送队列、事件记录里存的 JSON 的编码和解码。
 *
 * <p>发件箱和发送队列是临时的，处理完就删；里面会有未注册联系人的手机号明文（只有发给联系人的两个事件有），
 * 因为发短信要用。长期留着的事件记录、发送记录里没有手机号明文，只有打过码的。
 */
public final class NotifyPayloads {

    /** 发件箱、发送队列的 payload 列最长多少个字符。 */
    public static final int MAX_PAYLOAD_LENGTH = 4000;
    /** 事件记录的 variables 列最长多少个字符。 */
    public static final int MAX_VARIABLES_LENGTH = 2000;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private NotifyPayloads() {
    }

    /**
     * 发件箱里一行的内容。
     *
     * @param variables 变量
     * @param userIds   发布方指定的接收人；没有指定为空
     * @param mobile    未注册联系人的手机号；没有为 null
     */
    public record Outbox(Map<String, String> variables, List<Long> userIds, String mobile) {

        public Outbox {
            variables = variables == null ? Map.of() : new TreeMap<>(variables);
            userIds = userIds == null ? List.of() : List.copyOf(userIds);
        }

        @Override
        public String toString() {
            return "Outbox[variables=" + variables.keySet() + ", userIds=" + userIds.size() + "]";
        }
    }

    /**
     * 发送队列里一行的内容：发一次要用的全部东西。
     *
     * @param templateCode 外部通道在货袋子那边报备的模板编码
     * @param params       模板参数，就是事件的变量
     * @param userId       接收用户；发给未注册联系人时为 0
     * @param mobile       未注册联系人的手机号；发给用户时为 null
     */
    public record Send(String templateCode, Map<String, String> params, long userId, String mobile) {

        public Send {
            params = params == null ? Map.of() : new TreeMap<>(params);
        }

        @Override
        public String toString() {
            return "Send[templateCode=" + templateCode + ", userId=" + userId + "]";
        }
    }

    public static String encode(Object payload) {
        try {
            return MAPPER.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("通知内容写不成 JSON", e);
        }
    }

    public static Outbox decodeOutbox(String json) {
        return decode(json, Outbox.class);
    }

    public static Send decodeSend(String json) {
        return decode(json, Send.class);
    }

    private static <T> T decode(String json, Class<T> type) {
        try {
            return MAPPER.readValue(json, type);
        } catch (JsonProcessingException e) {
            // 不带原文：里面可能有手机号
            throw new IllegalStateException("通知内容不是能认的 JSON");
        }
    }

    /** 手机号只留前三后四。 */
    public static String maskMobile(String mobile) {
        if (mobile == null || mobile.length() < 8) {
            return "***";
        }
        return mobile.substring(0, 3) + "****" + mobile.substring(mobile.length() - 4);
    }
}
