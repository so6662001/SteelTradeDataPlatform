package com.sdp.common.web;

import com.sdp.common.context.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 给每个请求一个追踪号，写进请求上下文、日志和响应头；请求结束时清理上下文。
 *
 * <p>追踪号的格式是 req- 加 16 位十六进制。请求头里带了格式正确的追踪号就沿用（服务之间调用时用），
 * 格式不对的一律不用，另外生成，免得把外面传进来的任意内容写进日志。
 */
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";
    public static final Pattern FORMAT = Pattern.compile("req-[0-9a-f]{16}");

    private static final SecureRandom RANDOM = new SecureRandom();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 出错后转到错误页时会再进来一次，这时沿用第一次已经写进响应头的追踪号
        String requestId = response.getHeader(HEADER);
        if (requestId == null) {
            requestId = request.getHeader(HEADER);
        }
        if (requestId == null || !FORMAT.matcher(requestId).matches()) {
            requestId = newRequestId();
        }
        RequestContext.setRequestId(requestId);
        MDC.put(MDC_KEY, requestId);
        response.setHeader(HEADER, requestId);
        try {
            chain.doFilter(request, response);
        } finally {
            RequestContext.clear();
            MDC.remove(MDC_KEY);
        }
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    public static String newRequestId() {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return "req-" + HexFormat.of().formatHex(bytes);
    }
}
