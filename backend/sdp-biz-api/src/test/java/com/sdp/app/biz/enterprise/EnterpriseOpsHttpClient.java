package com.sdp.app.biz.enterprise;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 运营侧应用级测试里当浏览器用：通过替身的登录页登录，带着登录 Cookie 调页面接口。不跟随跳转、不自动带 Cookie。
 */
final class EnterpriseOpsHttpClient {

    private static final String COOKIE_NAME = "SDP_STUB_LOGIN";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private final String base;
    private final Map<String, String> cookies = new HashMap<>();

    EnterpriseOpsHttpClient(int port) {
        this.base = "http://127.0.0.1:" + port;
    }

    /** 一次调用的结果。 */
    record Reply(int status, JsonNode body, String raw) {

        int code() {
            return body.get("code").asInt();
        }

        JsonNode data() {
            return body.get("data");
        }

        /** 断言成功并返回 data。 */
        JsonNode ok() {
            assertThat(status).as("HTTP 状态，响应：%s", raw).isEqualTo(200);
            assertThat(code()).isZero();
            assertThat(fieldNames(body)).containsExactly("code", "message", "requestId", "data");
            return data();
        }

        /** 断言被拒绝：HTTP 状态和错误码都对，data 为空。 */
        void denied(int httpStatus, int code) {
            assertThat(code()).as("错误码，响应：%s", raw).isEqualTo(code);
            assertThat(status).as("HTTP 状态，响应：%s", raw).isEqualTo(httpStatus);
            assertThat(body.get("data").isNull()).isTrue();
            assertThat(fieldNames(body)).containsExactly("code", "message", "requestId", "data");
        }
    }

    static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }

    /** account 为 null 是不登录。同一个账号只登录一次。 */
    Reply get(String account, String path) {
        return send(account, HttpRequest.newBuilder(URI.create(base + path)).GET());
    }

    Reply post(String account, String path, Object body) {
        return send(account, HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json(body), StandardCharsets.UTF_8)));
    }

    Reply put(String account, String path, Object body) {
        return send(account, HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json(body), StandardCharsets.UTF_8)));
    }

    private static String json(Object body) {
        try {
            return body instanceof String text ? text : JSON.writeValueAsString(body);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private Reply send(String account, HttpRequest.Builder request) {
        if (account != null) {
            request.header("Cookie", COOKIE_NAME + "=" + cookies.computeIfAbsent(account, this::login));
        }
        HttpResponse<String> response = raw(request);
        try {
            return new Reply(response.statusCode(), JSON.readTree(response.body()), response.body());
        } catch (IOException e) {
            throw new IllegalStateException("响应不是 JSON：" + response.body(), e);
        }
    }

    private String login(String account) {
        HttpResponse<String> response = raw(HttpRequest.newBuilder(URI.create(base + "/stub/identity/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "account=" + URLEncoder.encode(account, StandardCharsets.UTF_8) + "&redirect=%2F")));
        assertThat(response.statusCode()).as("以 %s 登录", account).isEqualTo(303);
        String setCookie = response.headers().firstValue("Set-Cookie").orElseThrow();
        return setCookie.substring(COOKIE_NAME.length() + 1, setCookie.indexOf(';'));
    }

    private HttpResponse<String> raw(HttpRequest.Builder request) {
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
