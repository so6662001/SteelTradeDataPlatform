package com.sdp.common.auth.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 跨站请求伪造的防护：改数据的请求（GET、HEAD、OPTIONS、TRACE 以外的方法）必须是本站页面发起的。
 *
 * <p>登录态放在浏览器自动携带的 Cookie 里，别的站点的页面可以让浏览器替用户发请求。防护有三层，这里是第二层：
 * <ol>
 *   <li>登录 Cookie 带 SameSite 属性，别的站点发起的 POST 请求浏览器不带 Cookie（由发 Cookie 的一方保证）。</li>
 *   <li>这里：看浏览器自己加的、页面脚本改不了的请求头。有 Sec-Fetch-Site 时，只放行 same-origin 和 none
 *       （none 是用户自己在地址栏、书签里发起的）；没有它但有 Origin 时，Origin 的主机和端口要和请求的 Host 一样。</li>
 *   <li>改数据的接口一律不用 GET，请求体用 JSON（页面表单发不出 application/json）。</li>
 * </ol>
 *
 * <p>两个请求头都没有的请求放行：浏览器发跨站的 POST 一定会带 Origin，都没有的是脚本、测试工具这类不会自动带 Cookie 的调用方。
 *
 * <p>反向代理改写了 Host 的部署，把页面的来源写进配置项 sdp.auth.trusted-origins（例如 https://sdp.example.com，多个用逗号分隔）。
 */
public class CrossSiteRequestGuard {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final Set<String> trustedOrigins;

    public CrossSiteRequestGuard(List<String> trustedOrigins) {
        this.trustedOrigins = trustedOrigins.stream()
                .map(origin -> origin.trim().toLowerCase(Locale.ROOT))
                .map(origin -> origin.endsWith("/") ? origin.substring(0, origin.length() - 1) : origin)
                .filter(origin -> !origin.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** 这个请求是不是该拒绝。 */
    public boolean rejects(HttpServletRequest request) {
        if (SAFE_METHODS.contains(request.getMethod().toUpperCase(Locale.ROOT))) {
            return false;
        }
        String origin = request.getHeader("Origin");
        if (origin != null && trustedOrigins.contains(origin.trim().toLowerCase(Locale.ROOT))) {
            return false;
        }
        String fetchSite = request.getHeader("Sec-Fetch-Site");
        if (fetchSite != null) {
            String value = fetchSite.trim().toLowerCase(Locale.ROOT);
            return !(value.equals("same-origin") || value.equals("none"));
        }
        if (origin != null) {
            return !sameAuthority(origin.trim(), request.getHeader("Host"));
        }
        return false;
    }

    private static boolean sameAuthority(String origin, String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(origin);
            if (uri.getScheme() == null || uri.getHost() == null) {
                // 包括 Origin: null（沙箱页面、跨站跳转后的表单提交）
                return false;
            }
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            String originAuthority = withPort(uri.getHost(), uri.getPort(), scheme);
            return originAuthority.equals(normalizeHost(host.trim(), scheme));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String normalizeHost(String hostHeader, String scheme) {
        String host = hostHeader;
        int port = -1;
        int colon = hostHeader.lastIndexOf(':');
        boolean ipv6WithoutPort = hostHeader.endsWith("]");
        if (colon > 0 && !ipv6WithoutPort) {
            host = hostHeader.substring(0, colon);
            try {
                port = Integer.parseInt(hostHeader.substring(colon + 1));
            } catch (NumberFormatException e) {
                return "";
            }
        }
        return withPort(host, port, scheme);
    }

    private static String withPort(String host, int port, String scheme) {
        int effective = port != -1 ? port : ("https".equals(scheme) ? 443 : 80);
        return host.toLowerCase(Locale.ROOT) + ":" + effective;
    }
}
