package com.sdp.ports.identity;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * 请求带来的、可能含有登录凭据的东西：Cookie 和请求头。
 *
 * <p>请求参数和请求体不在里面：登录凭据不从那里取。请求头的名字不分大小写。
 */
public final class LoginCredentials {

    private final Map<String, String> cookies;
    private final Map<String, String> headers;

    /**
     * @param cookies Cookie 名到值。同名的 Cookie 出现多次时由调用方只留第一个
     * @param headers 请求头名到值
     */
    public LoginCredentials(Map<String, String> cookies, Map<String, String> headers) {
        this.cookies = cookies == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(cookies));
        Map<String, String> lowered = new TreeMap<>();
        if (headers != null) {
            headers.forEach((name, value) -> lowered.putIfAbsent(name.toLowerCase(Locale.ROOT), value));
        }
        this.headers = Collections.unmodifiableMap(lowered);
    }

    public static LoginCredentials ofCookie(String name, String value) {
        return new LoginCredentials(Map.of(name, value), Map.of());
    }

    public static LoginCredentials none() {
        return new LoginCredentials(Map.of(), Map.of());
    }

    /** Cookie 的值；没有时为 null。 */
    public String cookie(String name) {
        return cookies.get(name);
    }

    /** 请求头的值；没有时为 null。 */
    public String header(String name) {
        return headers.get(name.toLowerCase(Locale.ROOT));
    }

    /** 凭据不进日志：这里只写有几项。 */
    @Override
    public String toString() {
        return "LoginCredentials[cookies=" + cookies.size() + ", headers=" + headers.size() + "]";
    }
}
