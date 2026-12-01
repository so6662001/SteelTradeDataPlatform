package com.sdp.app.gateway.pipeline;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCredential;
import com.sdp.access.gateway.AccessSignature;
import com.sdp.app.gateway.open.OpenApi;
import com.sdp.app.gateway.open.OpenCall;
import com.sdp.app.gateway.open.OpenClock;
import com.sdp.app.gateway.pipeline.GatewayFakes.CountingKey;
import com.sdp.app.gateway.pipeline.GatewayFakes.FakeEnterprises;
import com.sdp.app.gateway.pipeline.GatewayFakes.FakeParams;
import com.sdp.app.gateway.pipeline.GatewayFakes.FakeReader;
import com.sdp.app.gateway.pipeline.GatewayFakes.ListCallLog;
import com.sdp.app.gateway.pipeline.GatewayFakes.MemoryStore;
import com.sdp.app.gateway.pipeline.GatewayFakes.TestClock;
import com.sdp.common.context.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * 把过滤器和一组替身装在一起，不起应用、不连外部系统。一个测试用一个，互不影响。
 */
final class FilterHarness {

    static final String PREFIX = "it:gw:unit:";
    static final String SANDBOX_HOST = "sandbox-openapi.localhost";
    static final String PROD_HOST = "openapi.localhost";
    static final ObjectMapper JSON = new ObjectMapper();

    /** 测试用的几个开放接口，声明各不相同。 */
    @SuppressWarnings("unused")
    static final class SampleApis {

        @GetMapping("/openapi/v1/ping")
        @OpenApi(rateLimited = false)
        public void ping() {
        }

        @PostMapping("/openapi/v1/it/upload")
        @OpenApi(acceptsData = true, idempotent = true, rowsField = "rows")
        public void upload() {
        }

        @PostMapping("/openapi/v1/it/query")
        @OpenApi
        public void query() {
        }

        @GetMapping("/openapi/v1/it/items/{id}")
        @OpenApi
        public void item() {
        }

        @PostMapping("/openapi/v1/it/tiny")
        @OpenApi(maxBodyBytes = 16)
        public void tiny() {
        }
    }

    /** 一个应用和它的密钥明文。 */
    record App(long appId, String appKey, long enterpriseId, AccessEnv env, String secret, CountingKey key) {
    }

    /** 一次调用的结果。 */
    record Reply(int status, JsonNode body, String raw, Map<String, String> headers) {

        int code() {
            return body.path("code").asInt(-1);
        }

        String message() {
            return body.path("message").asText();
        }
    }

    /** 处理方法做什么。 */
    interface Handler {
        void handle(HttpServletRequest request, HttpServletResponse response) throws IOException;
    }

    final TestClock clock = new TestClock(Instant.parse("2026-12-01T02:00:00Z"));
    final FakeReader reader = new FakeReader();
    final FakeEnterprises enterprises = new FakeEnterprises();
    final FakeParams params = new FakeParams();
    final MemoryStore store = new MemoryStore(clock);
    final ListCallLog callLog = new ListCallLog();
    final GatewayMeter meter = new GatewayMeter(null);
    final GatewayProperties properties = new GatewayProperties();
    final AtomicInteger handled = new AtomicInteger();
    final List<OpenCall> calls = new ArrayList<>();
    final AtomicLong ids = new AtomicLong(1_000);
    final AtomicLong nonces = new AtomicLong();
    volatile Handler handler = (request, response) -> {
        response.setStatus(202);
        response.setContentType("application/json;charset=UTF-8");
        response.getOutputStream().write(("{\"code\":0,\"message\":\"已受理\",\"requestId\":\"req-x\",\"data\":{\"n\":"
                + handled.get() + "}}").getBytes(StandardCharsets.UTF_8));
    };
    private OpenApiFilter filter;
    private boolean masterKeyMissing;

    FilterHarness() {
        properties.getRedis().setKeyPrefix(PREFIX);
        properties.setSandboxHosts(List.of(SANDBOX_HOST));
    }

    /** 假装网关没有主密钥来源。要在第一次调用之前设。 */
    void withoutMasterKey() {
        masterKeyMissing = true;
    }

    static OpenEndpointRegistry registryOf(Class<?> controller) {
        Map<RequestMappingInfo, HandlerMethod> methods = new LinkedHashMap<>();
        RequestMappingInfo.BuilderConfiguration options = new RequestMappingInfo.BuilderConfiguration();
        options.setPatternParser(new PathPatternParser());
        Object bean;
        try {
            bean = controller.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        for (Method method : controller.getDeclaredMethods()) {
            RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
            if (mapping == null) {
                continue;
            }
            RequestMethod[] verbs = mapping.method();
            methods.put(RequestMappingInfo.paths(mapping.path()).methods(verbs).options(options).build(),
                    new HandlerMethod(bean, method));
        }
        return new OpenEndpointRegistry(methods);
    }

    private OpenApiFilter filter() {
        if (filter == null) {
            OpenEndpointRegistry registry = registryOf(SampleApis.class);
            filter = new OpenApiFilter(() -> registry,
                    new CredentialCache(masterKeyMissing ? null : reader, properties.getCredentialCheckInterval(),
                            () -> clock.millis() * 1_000_000L),
                    new EnterpriseGate(enterprises, params, properties.getEnterpriseCacheTtl(),
                            () -> clock.millis() * 1_000_000L),
                    store, params, new ClientAddress(properties.getTrustedProxies()), properties, JSON,
                    new OpenClock(clock), callLog, ids::incrementAndGet, meter);
        }
        return filter;
    }

    /** 登记一个启用的应用，企业状态是正常。密钥明文由两段拼成，不是真的密钥。 */
    App app(long enterpriseId, AccessEnv env) {
        long appId = ids.incrementAndGet();
        String appKey = env.appKeyPrefix() + "unit" + appId;
        String secret = "unit-secret-" + appId + "-" + env.name();
        CountingKey key = new CountingKey(secret);
        reader.put(GatewayFakes.credential(appId, appKey, enterpriseId, env, AccessAppStatus.ENABLED, 1, null,
                List.of(GatewayFakes.key(appId * 10, key, LocalDateTime.of(2027, 6, 1, 0, 0)))));
        enterprises.status.putIfAbsent(enterpriseId, "NORMAL");
        return new App(appId, appKey, enterpriseId, env, secret, key);
    }

    /** 改应用：状态、白名单、密钥，版本号加 1。 */
    void replace(App app, AccessAppStatus status, List<String> whitelist, List<AccessCredential.SigningKey> keys) {
        AccessCredential old = reader.apps.get(app.appKey());
        reader.put(GatewayFakes.credential(app.appId(), app.appKey(), app.enterpriseId(), app.env(), status,
                old.version() + 1, whitelist, keys == null ? old.keys() : keys));
    }

    /** 一次请求。默认各项都是对的，测试里只改要测的那一项。 */
    final class Call {
        private final App app;
        private final String method;
        private final String path;
        private String query;
        private byte[] body = new byte[0];
        private String host;
        private String remoteAddr = "198.51.100.7";
        private Long timestamp;
        private String nonce;
        private boolean declareLength = true;
        private final Map<String, String> headers = new LinkedHashMap<>();
        private final List<String> removed = new ArrayList<>();
        private String signedBody;
        private String signedPath;

        private Call(App app, String method, String path) {
            this.app = app;
            this.method = method;
            this.path = path;
            this.host = app != null && app.env() == AccessEnv.SANDBOX ? SANDBOX_HOST : PROD_HOST;
        }

        Call query(String value) {
            this.query = value;
            return this;
        }

        Call body(String value) {
            this.body = value.getBytes(StandardCharsets.UTF_8);
            return this;
        }

        Call body(byte[] value) {
            this.body = value;
            return this;
        }

        Call host(String value) {
            this.host = value;
            return this;
        }

        Call from(String value) {
            this.remoteAddr = value;
            return this;
        }

        Call timestamp(long value) {
            this.timestamp = value;
            return this;
        }

        Call nonce(String value) {
            this.nonce = value;
            return this;
        }

        Call idempotencyKey(String value) {
            return header(OpenApiFilter.HEADER_IDEMPOTENCY_KEY, value);
        }

        /** 加一个请求头，或者盖掉自动算出来的那个。 */
        Call header(String name, String value) {
            headers.put(name, value);
            return this;
        }

        Call without(String name) {
            removed.add(name);
            return this;
        }

        /** 签名时用的请求体和实际发的不一样（发出去以后被改了）。 */
        Call signedOverBody(String value) {
            this.signedBody = value;
            return this;
        }

        /** 签名时用的路径（含查询串）和实际请求的不一样。 */
        Call signedOverPath(String value) {
            this.signedPath = value;
            return this;
        }

        /** 不告诉对方请求体多长（分块传输）。 */
        Call withoutContentLength() {
            this.declareLength = false;
            return this;
        }

        Reply send() {
            MockHttpServletRequest request = new MockHttpServletRequest(method, path) {
                @Override
                public int getContentLength() {
                    return declareLength ? super.getContentLength() : -1;
                }

                @Override
                public long getContentLengthLong() {
                    return declareLength ? super.getContentLengthLong() : -1;
                }
            };
            request.setQueryString(query);
            request.setRemoteAddr(remoteAddr);
            request.addHeader("Host", host);
            if (body.length > 0 || "POST".equals(method)) {
                request.setContent(body);
            }
            Map<String, String> all = new LinkedHashMap<>();
            if (app != null) {
                String ts = String.valueOf(timestamp == null ? clock.millis() : timestamp);
                String n = nonce == null ? "nonce-unit-" + String.format("%08d", nonces.incrementAndGet()) : nonce;
                String pathWithQuery = signedPath != null ? signedPath : query == null ? path : path + "?" + query;
                byte[] signed = signedBody == null ? body : signedBody.getBytes(StandardCharsets.UTF_8);
                all.put(OpenApiFilter.HEADER_APP_KEY, app.appKey());
                all.put(OpenApiFilter.HEADER_TIMESTAMP, ts);
                all.put(OpenApiFilter.HEADER_NONCE, n);
                all.put(OpenApiFilter.HEADER_SIGNATURE,
                        AccessSignature.sign(AccessSignature.keyOf(app.secret().getBytes(StandardCharsets.UTF_8)),
                                AccessSignature.signingString(method, pathWithQuery, ts, n, signed)));
            }
            all.putAll(headers);
            removed.forEach(all::remove);
            all.forEach(request::addHeader);

            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain chain = (req, res) -> {
                handled.incrementAndGet();
                calls.add(OpenCall.of((HttpServletRequest) req));
                handler.handle((HttpServletRequest) req, (HttpServletResponse) res);
            };
            RequestContext.setRequestId("req-unit");
            try {
                filter().doFilter(request, response, chain);
            } catch (IOException | jakarta.servlet.ServletException e) {
                throw new IllegalStateException(e);
            } finally {
                RequestContext.clear();
            }
            String raw = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
            Map<String, String> responseHeaders = new LinkedHashMap<>();
            response.getHeaderNames().forEach(name -> responseHeaders.put(name, response.getHeader(name)));
            try {
                return new Reply(response.getStatus(), raw.isEmpty() ? JSON.nullNode() : JSON.readTree(raw), raw,
                        responseHeaders);
            } catch (IOException e) {
                throw new IllegalStateException("响应不是 JSON：" + raw, e);
            }
        }
    }

    Call get(App app, String path) {
        return new Call(app, "GET", path);
    }

    Call post(App app, String path) {
        return new Call(app, "POST", path);
    }

    Call ping(App app) {
        return get(app, "/openapi/v1/ping");
    }

    /** 往收数据的接口传 rows 行，幂等键每次不一样。 */
    Call upload(App app, int rows) {
        return post(app, "/openapi/v1/it/upload").body(rowsBody(rows))
                .idempotencyKey("B" + ids.incrementAndGet());
    }

    static String rowsBody(int rows) {
        StringBuilder json = new StringBuilder("{\"batchDate\":\"2026-12-01\",\"rows\":[");
        for (int i = 0; i < rows; i++) {
            json.append(i == 0 ? "" : ",").append("{\"lineNo\":").append(i + 1).append(",\"tags\":[\"a\",\"b\"]}");
        }
        return json.append("]}").toString();
    }

    void advance(Duration duration) {
        clock.advance(duration);
    }

    /** 存储里以某个前缀开头的键。 */
    List<String> keys(String kind) {
        return store.keys().stream().filter(key -> key.startsWith(PREFIX + kind + ":")).sorted().toList();
    }
}
