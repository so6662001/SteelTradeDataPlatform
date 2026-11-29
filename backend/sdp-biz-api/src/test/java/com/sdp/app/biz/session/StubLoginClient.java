package com.sdp.app.biz.session;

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
import java.util.Map;

/**
 * 测试里当浏览器用：不跟随跳转、不自动带 Cookie，Cookie 由测试自己拿、自己带，这样伪造和篡改都能做。
 */
final class StubLoginClient {

    static final String COOKIE_NAME = "SDP_STUB_LOGIN";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private final String base;

    StubLoginClient(int port) {
        this.base = "http://127.0.0.1:" + port;
    }

    /** 一次调用的结果。 */
    record Reply(int status, JsonNode body, HttpResponse<String> raw) {

        int code() {
            return body.get("code").asInt();
        }

        JsonNode data() {
            return body.get("data");
        }
    }

    /** 通过替身的登录页登录，返回 Cookie 的值。 */
    String login(String account) {
        HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(base + "/stub/identity/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "account=" + URLEncoder.encode(account, StandardCharsets.UTF_8) + "&redirect=%2F")));
        assertThat(response.statusCode()).as("以 %s 登录", account).isEqualTo(303);
        String setCookie = response.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(setCookie).startsWith(COOKIE_NAME + "=").contains("HttpOnly").contains("SameSite=Lax");
        return setCookie.substring(COOKIE_NAME.length() + 1, setCookie.indexOf(';'));
    }

    Reply get(String path, String cookieValue, Map<String, String> headers) {
        return json(send(with(HttpRequest.newBuilder(URI.create(base + path)).GET(), cookieValue, headers)));
    }

    Reply get(String path, String cookieValue) {
        return get(path, cookieValue, Map.of());
    }

    Reply postJson(String path, String cookieValue, String body, Map<String, String> headers) {
        return json(send(with(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)), cookieValue, headers)));
    }

    Reply postJson(String path, String cookieValue, String body) {
        return postJson(path, cookieValue, body, Map.of());
    }

    HttpResponse<String> raw(HttpRequest.Builder request, String cookieValue) {
        return send(with(request, cookieValue, Map.of()));
    }

    String base() {
        return base;
    }

    private static HttpRequest.Builder with(HttpRequest.Builder request, String cookieValue,
            Map<String, String> headers) {
        if (cookieValue != null) {
            request.header("Cookie", COOKIE_NAME + "=" + cookieValue);
        }
        headers.forEach(request::header);
        return request;
    }

    private HttpResponse<String> send(HttpRequest.Builder request) {
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static Reply json(HttpResponse<String> response) {
        try {
            return new Reply(response.statusCode(), JSON.readTree(response.body()), response);
        } catch (IOException e) {
            throw new IllegalStateException("响应不是 JSON：" + response.body(), e);
        }
    }
}
