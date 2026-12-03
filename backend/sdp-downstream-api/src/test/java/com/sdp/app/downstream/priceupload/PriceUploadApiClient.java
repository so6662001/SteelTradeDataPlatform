package com.sdp.app.downstream.priceupload;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.JsonProcessingException;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 接口测试里当浏览器用：用替身登录页登录拿 Cookie，带着它走真的 HTTP。
 */
final class PriceUploadApiClient {

    private static final String COOKIE_NAME = "SDP_STUB_LOGIN";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private final Map<String, String> cookies = new ConcurrentHashMap<>();
    private final int port;

    PriceUploadApiClient(int port) {
        this.port = port;
    }

    /** 一次调用的结果。 */
    record Reply(int status, JsonNode body, String raw) {

        int code() {
            return body.get("code").asInt();
        }

        /** 成功：HTTP 200，code 是 0，统一结构。返回 data。 */
        JsonNode ok() {
            assertThat(status).as(raw).isEqualTo(200);
            assertThat(code()).as(raw).isZero();
            assertThat(fieldNames(body)).containsExactly("code", "message", "requestId", "data");
            return body.get("data");
        }

        /** 被拒绝：HTTP 状态和错误码对得上，data 是空，统一结构。 */
        void denied(int httpStatus, int errorCode) {
            assertThat(code()).as(raw).isEqualTo(errorCode);
            assertThat(status).as(raw).isEqualTo(httpStatus);
            assertThat(body.get("data").isNull()).as(raw).isTrue();
            assertThat(fieldNames(body)).containsExactly("code", "message", "requestId", "data");
        }
    }

    static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }

    static List<String> texts(JsonNode array, String field) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(field == null ? node.asText() : node.get(field).asText()));
        return values;
    }

    /** account 为 null 是不登录。 */
    Reply get(String account, String path) {
        return reply(send(HttpRequest.newBuilder(URI.create(base() + path)).GET(), account));
    }

    /** body 是 Map 之类的就转成 JSON，是字符串就原样发。 */
    Reply put(String account, String path, Object body) {
        return reply(send(HttpRequest.newBuilder(URI.create(base() + path)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json(body), StandardCharsets.UTF_8)), account));
    }

    /** body 是 Map 之类的就转成 JSON，是字符串就原样发；null 是不带请求体。 */
    Reply post(String account, String path, Object body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base() + path));
        if (body == null) {
            request.POST(HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json(body), StandardCharsets.UTF_8));
        }
        return reply(send(request, account));
    }

    private static String json(Object body) {
        if (body instanceof String text) {
            return text;
        }
        try {
            return JSON.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Reply reply(HttpResponse<String> response) {
        try {
            return new Reply(response.statusCode(), JSON.readTree(response.body()), response.body());
        } catch (IOException e) {
            throw new IllegalStateException("响应不是 JSON：" + response.statusCode() + " " + response.body(), e);
        }
    }

    private String cookieOf(String account) {
        return cookies.computeIfAbsent(account, name -> {
            HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(base() + "/stub/identity/login"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "account=" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "&redirect=%2F")), null);
            assertThat(response.statusCode()).as("以 %s 登录", name).isEqualTo(303);
            String setCookie = response.headers().firstValue("Set-Cookie").orElseThrow();
            return setCookie.substring(COOKIE_NAME.length() + 1, setCookie.indexOf(';'));
        });
    }

    private String base() {
        return "http://127.0.0.1:" + port;
    }

    private HttpResponse<String> send(HttpRequest.Builder request, String account) {
        if (account != null) {
            request.header("Cookie", COOKIE_NAME + "=" + cookieOf(account));
        }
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
