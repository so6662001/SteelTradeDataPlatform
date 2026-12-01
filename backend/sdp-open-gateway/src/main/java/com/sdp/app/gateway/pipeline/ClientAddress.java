package com.sdp.app.gateway.pipeline;

import com.sdp.access.IpWhitelist;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Locale;

/**
 * 一次调用的来源地址（判断 IP 白名单用）和它打到的域名（判断是沙箱地址还是正式地址用）。
 *
 * <p>默认只认直接连过来的对端地址和请求自己的 Host。X-Forwarded-For、X-Forwarded-Host 谁都能随便写，
 * 只有直接连过来的对端是配置里登记的反向代理时才看：取 X-Forwarded-For 里从右往左第一个不是反向代理的地址。
 */
public final class ClientAddress {

    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final String FORWARDED_HOST = "X-Forwarded-Host";

    private final IpWhitelist trustedProxies;

    public ClientAddress(List<String> trustedProxies) {
        this.trustedProxies = trustedProxies == null || trustedProxies.isEmpty() ? null
                : IpWhitelist.parse(trustedProxies);
    }

    public String remoteAddress(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        if (!viaTrustedProxy(peer)) {
            return peer;
        }
        String forwarded = request.getHeader(FORWARDED_FOR);
        if (forwarded == null || forwarded.isBlank()) {
            return peer;
        }
        String[] hops = forwarded.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = hops[i].trim();
            if (!hop.isEmpty() && !trustedProxies.contains(hop)) {
                return hop;
            }
        }
        return peer;
    }

    /** 请求打到的域名，小写、不带端口。 */
    public String host(HttpServletRequest request) {
        String host = null;
        if (viaTrustedProxy(request.getRemoteAddr())) {
            host = request.getHeader(FORWARDED_HOST);
        }
        if (host == null || host.isBlank()) {
            host = request.getHeader("Host");
        }
        if (host == null) {
            return "";
        }
        host = host.split(",")[0].trim().toLowerCase(Locale.ROOT);
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            return end > 0 ? host.substring(0, end + 1) : host;
        }
        int colon = host.lastIndexOf(':');
        return colon > 0 ? host.substring(0, colon) : host;
    }

    private boolean viaTrustedProxy(String peer) {
        return trustedProxies != null && peer != null && trustedProxies.contains(peer);
    }
}
