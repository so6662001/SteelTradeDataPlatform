package com.sdp.common.auth.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

class CrossSiteRequestGuardTest {

    private final CrossSiteRequestGuard guard = new CrossSiteRequestGuard(List.of());

    private static MockHttpServletRequest request(String method, String host) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/biz/x");
        if (host != null) {
            request.addHeader("Host", host);
        }
        return request;
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "HEAD", "OPTIONS", "TRACE", "get"})
    void 不改数据的方法不检查(String method) {
        MockHttpServletRequest request = request(method, "sdp.example.com");
        request.addHeader("Origin", "https://evil.example");
        request.addHeader("Sec-Fetch-Site", "cross-site");
        assertThat(guard.rejects(request)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    void 改数据的方法_别的站点发起的拒绝(String method) {
        MockHttpServletRequest request = request(method, "sdp.example.com");
        request.addHeader("Origin", "https://evil.example");
        assertThat(guard.rejects(request)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"same-origin,false", "none,false", "same-site,true", "cross-site,true", "SAME-ORIGIN,false",
            "garbage,true"})
    void 有SecFetchSite时只放行同源和用户自己发起的(String value, boolean rejected) {
        MockHttpServletRequest request = request("POST", "sdp.example.com");
        request.addHeader("Sec-Fetch-Site", value);
        assertThat(guard.rejects(request)).isEqualTo(rejected);
    }

    @Test
    void SecFetchSite说是跨站时_Origin写成本站也没用() {
        MockHttpServletRequest request = request("POST", "sdp.example.com");
        request.addHeader("Sec-Fetch-Site", "cross-site");
        request.addHeader("Origin", "https://sdp.example.com");
        assertThat(guard.rejects(request)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "https://sdp.example.com,sdp.example.com,false",
            "https://sdp.example.com:443,sdp.example.com,false",
            "http://sdp.example.com,sdp.example.com:80,false",
            "http://localhost:18106,localhost:18106,false",
            "https://SDP.example.com,sdp.EXAMPLE.com,false",
            "http://[::1]:8106,[::1]:8106,false",
            "https://sdp.example.com,sdp.example.com:8443,true",
            "https://sdp.example.com.evil.example,sdp.example.com,true",
            "https://evil.example,sdp.example.com,true",
            "https://sub.sdp.example.com,sdp.example.com,true",
            "http://localhost:18105,localhost:18106,true",
            "null,sdp.example.com,true",
            "not a url,sdp.example.com,true",
            "sdp.example.com,sdp.example.com,true",
            "https://sdp.example.com,sdp.example.com:abc,true"})
    void 没有SecFetchSite时_Origin的主机和端口要和Host一样(String origin, String host, boolean rejected) {
        MockHttpServletRequest request = request("POST", host);
        request.addHeader("Origin", origin);
        assertThat(guard.rejects(request)).isEqualTo(rejected);
    }

    @Test
    void 有Origin但没有Host_拒绝() {
        MockHttpServletRequest request = request("POST", null);
        request.addHeader("Origin", "https://sdp.example.com");
        assertThat(guard.rejects(request)).isTrue();
    }

    @Test
    void 两个请求头都没有的是非浏览器的调用方_放行() {
        assertThat(guard.rejects(request("POST", "sdp.example.com"))).isFalse();
    }

    @Test
    void 配置了可信来源的_即使Host被反向代理改写也放行_别的来源照样拒绝() {
        CrossSiteRequestGuard configured = new CrossSiteRequestGuard(
                List.of(" https://sdp.example.com/ ", "", "http://localhost:5173"));

        MockHttpServletRequest trusted = request("POST", "biz-api:8106");
        trusted.addHeader("Origin", "https://sdp.example.com");
        trusted.addHeader("Sec-Fetch-Site", "same-site");
        assertThat(configured.rejects(trusted)).isFalse();

        MockHttpServletRequest dev = request("POST", "biz-api:8106");
        dev.addHeader("Origin", "http://localhost:5173");
        assertThat(configured.rejects(dev)).isFalse();

        MockHttpServletRequest other = request("POST", "biz-api:8106");
        other.addHeader("Origin", "https://evil.example");
        assertThat(configured.rejects(other)).isTrue();

        MockHttpServletRequest prefix = request("POST", "biz-api:8106");
        prefix.addHeader("Origin", "https://sdp.example.com.evil.example");
        assertThat(configured.rejects(prefix)).isTrue();
    }
}
