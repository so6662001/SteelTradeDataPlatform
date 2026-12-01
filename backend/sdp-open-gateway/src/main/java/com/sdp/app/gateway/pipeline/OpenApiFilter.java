package com.sdp.app.gateway.pipeline;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCredential;
import com.sdp.access.gateway.AccessSignature;
import com.sdp.app.gateway.open.OpenCall;
import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.app.gateway.open.OpenClock;
import com.sdp.app.gateway.open.OpenErrorCode;
import com.sdp.app.gateway.redis.GatewayStore;
import com.sdp.app.gateway.redis.GatewayStore.RateDecision;
import com.sdp.app.gateway.redis.GatewayStoreException;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * 开放接口的总闸：/openapi/ 下的每个请求先过这里，全部检查通过才进处理方法。
 *
 * <p>检查的顺序（照 PRD 的 FL-03、SQ-01，便宜的在前、要动 Redis 的在验签之后）：
 * <ol>
 *   <li>找到接口和它声明的检查；</li>
 *   <li>应用标识：格式、有没有这个应用（本地缓存）；</li>
 *   <li>应用的环境和请求打到的地址是不是一个环境、应用停没停用、有没有还能用的密钥；</li>
 *   <li>时间戳、随机串、签名这三个请求头的格式，时间戳偏差；</li>
 *   <li>IP 白名单；</li>
 *   <li>读请求体，同时卡大小；</li>
 *   <li>验签；</li>
 *   <li>随机串有没有用过（Redis）；</li>
 *   <li>限流（Redis）；</li>
 *   <li>幂等键：受理过的原样返回第一次的响应（Redis）；</li>
 *   <li>企业的板块状态；</li>
 *   <li>行数。</li>
 * </ol>
 * 随机串、限流、幂等键都排在验签之后：没验过签的请求不许占用别人的随机串、额度和幂等键。
 * Redis、业务库不可用时一律拒绝（对外 5002），不放行。
 *
 * <p>沙箱和正式分开：随机串、限流、幂等键的键里都带环境；调用方的环境只看应用本身，不看请求里的任何东西。
 */
public final class OpenApiFilter extends OncePerRequestFilter {

    public static final String HEADER_APP_KEY = "X-App-Key";
    public static final String HEADER_TIMESTAMP = "X-Timestamp";
    public static final String HEADER_NONCE = "X-Nonce";
    public static final String HEADER_SIGNATURE = "X-Signature";
    public static final String HEADER_IDEMPOTENCY_KEY = "X-Idempotency-Key";

    private static final Logger log = LoggerFactory.getLogger(OpenApiFilter.class);

    private static final Pattern APP_KEY = Pattern.compile("[A-Za-z0-9]{6,32}");
    private static final Pattern TIMESTAMP = Pattern.compile("[0-9]{13}");
    private static final Pattern NONCE = Pattern.compile("[A-Za-z0-9_-]{16,32}");
    private static final Pattern SIGNATURE = Pattern.compile("[0-9a-fA-F]{64}");
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_.:-]{1,64}");

    private static final long BYTES_PER_MEGABYTE = 1024L * 1024L;
    private static final int READ_BUFFER_BYTES = 8192;
    private static final int MAX_STORED_RESPONSE_BYTES = 64 * 1024;
    private static final String IN_FLIGHT = "P";
    private static final String DONE_PREFIX = "D";
    private static final long MILLIS_PER_MINUTE = 60_000L;
    private static final String JSON_UTF8 = "application/json;charset=UTF-8";
    private static final long UNAVAILABLE_LOG_INTERVAL_NANOS = 10_000_000_000L;

    private final Supplier<OpenEndpointRegistry> registry;
    private final CredentialCache credentials;
    private final EnterpriseGate enterprises;
    private final GatewayStore store;
    private final ParamReader params;
    private final ClientAddress clientAddress;
    private final GatewayProperties properties;
    private final ObjectMapper objectMapper;
    private final OpenClock clock;
    private final CallLogSink callLog;
    private final IdGenerator idGenerator;
    private final GatewayMeter meter;
    private final List<String> sandboxHosts;
    private final String keyPrefix;
    /** 没通过验签的调用记日志的次数：应用标识 -> {哪一分钟, 这一分钟记了几条}。 */
    private final Map<Long, long[]> unverifiedLogged = new ConcurrentHashMap<>();
    private final Map<GatewayErrorCode, long[]> unavailableLogged = new ConcurrentHashMap<>();

    public OpenApiFilter(Supplier<OpenEndpointRegistry> registry, CredentialCache credentials, EnterpriseGate enterprises,
            GatewayStore store, ParamReader params, ClientAddress clientAddress, GatewayProperties properties,
            ObjectMapper objectMapper, OpenClock clock, CallLogSink callLog, IdGenerator idGenerator,
            GatewayMeter meter) {
        this.registry = registry;
        this.credentials = credentials;
        this.enterprises = enterprises;
        this.store = store;
        this.params = params;
        this.clientAddress = clientAddress;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.callLog = callLog;
        this.idGenerator = idGenerator;
        this.meter = meter;
        this.sandboxHosts = properties.getSandboxHosts().stream().map(host -> host.trim().toLowerCase(Locale.ROOT))
                .filter(host -> !host.isEmpty()).toList();
        this.keyPrefix = properties.getRedis().getKeyPrefix();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !OpenEndpointRegistry.isOpenPath(request.getRequestURI());
    }

    /** 一次调用走到哪一步了、最后是什么结果。写调用日志和计数用。 */
    private static final class Trace {
        private final long startNanos = System.nanoTime();
        private OpenEndpoint endpoint;
        private AccessCredential credential;
        private boolean verified;
        private String idempotencyKey;
        private Integer rowCount;
        private OpenCall call;
        private int httpStatus;
        private int resultCode;
        private String resultMessage;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Trace trace = new Trace();
        try {
            handle(request, response, chain, trace);
        } catch (OpenReject reject) {
            if (reject.internal() != null) {
                logUnavailable(reject, trace);
            }
            writeError(response, reject.errorCode(), reject.getMessage(), reject.retryAfterSeconds(), trace);
        } finally {
            finish(request, trace);
        }
    }

    private void handle(HttpServletRequest request, HttpServletResponse response, FilterChain chain, Trace trace)
            throws ServletException, IOException {
        OpenEndpointRegistry.Match match = registry.get().match(request.getMethod(), request.getRequestURI());
        if (match.endpoint() == null) {
            throw OpenReject.of(match.methodNotAllowed() ? CommonErrorCode.METHOD_NOT_ALLOWED
                    : CommonErrorCode.ENDPOINT_NOT_FOUND);
        }
        OpenEndpoint endpoint = match.endpoint();
        trace.endpoint = endpoint;

        // ---- 应用 ----
        String appKey = request.getHeader(HEADER_APP_KEY);
        if (appKey == null || !APP_KEY.matcher(appKey).matches()) {
            throw OpenReject.of(OpenErrorCode.INVALID_APP);
        }
        AccessCredential credential;
        try {
            credential = credentials.find(appKey).orElse(null);
        } catch (CredentialCache.MasterKeyMissing e) {
            throw OpenReject.unavailable(GatewayErrorCode.MASTER_KEY_MISSING, null);
        } catch (DataAccessException e) {
            throw OpenReject.unavailable(GatewayErrorCode.DATABASE_UNAVAILABLE, e);
        }
        if (credential == null) {
            throw OpenReject.of(OpenErrorCode.INVALID_APP);
        }
        trace.credential = credential;
        LocalDateTime now = clock.now();
        if (!sandboxHosts.isEmpty()) {
            AccessEnv addressEnv = sandboxHosts.contains(clientAddress.host(request)) ? AccessEnv.SANDBOX
                    : AccessEnv.PROD;
            if (addressEnv != credential.env()) {
                throw OpenReject.of(OpenErrorCode.INVALID_APP);
            }
        }
        if (!credential.enabled() || !credential.hasUsableKey(now)) {
            throw OpenReject.of(OpenErrorCode.INVALID_APP);
        }

        // ---- 时间戳、随机串、签名的格式 ----
        ParamSnapshot snapshot = params.snapshot();
        String timestamp = requiredHeader(request, HEADER_TIMESTAMP, TIMESTAMP);
        long toleranceMillis = snapshot.intValue(PlatformParams.INGEST_TIMESTAMP_TOLERANCE_MINUTES)
                * MILLIS_PER_MINUTE;
        if (Math.abs(clock.millis() - Long.parseLong(timestamp)) > toleranceMillis) {
            throw OpenReject.of(OpenErrorCode.TIMESTAMP_EXPIRED);
        }
        String nonce = requiredHeader(request, HEADER_NONCE, NONCE);
        String signature = request.getHeader(HEADER_SIGNATURE);
        if (signature == null || !SIGNATURE.matcher(signature).matches()) {
            throw OpenReject.of(OpenErrorCode.INVALID_SIGNATURE);
        }

        // ---- IP 白名单 ----
        if (!credential.ipAllowed(clientAddress.remoteAddress(request))) {
            throw OpenReject.of(OpenErrorCode.IP_NOT_ALLOWED);
        }

        // ---- 请求体和大小 ----
        byte[] body = readBody(request, bodyLimit(endpoint, snapshot));

        // ---- 验签 ----
        String query = request.getQueryString();
        String pathWithQuery = query == null ? request.getRequestURI() : request.getRequestURI() + "?" + query;
        String signingString = AccessSignature.signingString(request.getMethod(), pathWithQuery, timestamp, nonce,
                body);
        if (!credential.signatureValid(signingString, signature, now)) {
            throw OpenReject.of(OpenErrorCode.INVALID_SIGNATURE);
        }
        trace.verified = true;
        OpenCaller caller = new OpenCaller(credential.enterpriseId(), credential.appId(), credential.appKey(),
                credential.env(), credential.sourceSystem());
        String env = caller.env().name().toLowerCase(Locale.ROOT);

        EnterpriseGate.State enterprise;
        String idempotencyRedisKey = null;
        try {
            // ---- 随机串 ----
            Duration nonceTtl = Duration.ofMillis(2 * toleranceMillis).plus(properties.getNonceExtraTtl());
            if (!store.putIfAbsent(keyPrefix + "nonce:" + env + ":" + caller.appKey() + ":" + nonce, "1", nonceTtl)) {
                throw OpenReject.of(OpenErrorCode.NONCE_REPLAYED);
            }

            enterprise = enterpriseState(caller.enterpriseId());

            // ---- 限流：同一家企业同一个环境的所有应用共用一个桶 ----
            if (endpoint.rateLimited()) {
                int capacity = Math.max(1, (int) Math.ceil(enterprise.ratePerMinute() / 60.0))
                        * Math.max(1, properties.getRateBurstSeconds());
                RateDecision decision = store.takeToken(keyPrefix + "rate:" + env + ":" + caller.enterpriseId(),
                        Math.max(1, enterprise.ratePerMinute()), capacity);
                if (!decision.allowed()) {
                    throw OpenReject.retryLater(CommonErrorCode.TOO_MANY_REQUESTS,
                            (int) Math.max(1, (decision.retryAfterMillis() + 999) / 1000));
                }
            }

            // ---- 幂等键 ----
            if (endpoint.idempotent()) {
                String key = request.getHeader(HEADER_IDEMPOTENCY_KEY);
                if (key == null || key.isBlank()) {
                    throw OpenReject.of(CommonErrorCode.REQUIRED_FIELD_MISSING,
                            CommonErrorCode.REQUIRED_FIELD_MISSING.message() + "：" + HEADER_IDEMPOTENCY_KEY);
                }
                if (!IDEMPOTENCY_KEY.matcher(key).matches()) {
                    throw OpenReject.of(CommonErrorCode.INVALID_FIELD_FORMAT,
                            CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：" + HEADER_IDEMPOTENCY_KEY);
                }
                trace.idempotencyKey = key;
                idempotencyRedisKey = keyPrefix + "idem:" + env + ":" + caller.enterpriseId() + ":" + caller.appId()
                        + ":" + endpoint.api() + ":" + key;
                if (!store.putIfAbsent(idempotencyRedisKey, IN_FLIGHT, properties.getIdempotency().getInFlightTtl())) {
                    String stored = store.get(idempotencyRedisKey).orElse(IN_FLIGHT);
                    if (stored.startsWith(DONE_PREFIX)) {
                        replay(response, stored.substring(DONE_PREFIX.length()), trace);
                        return;
                    }
                    throw OpenReject.unavailable(GatewayErrorCode.IDEMPOTENT_IN_FLIGHT, null);
                }
            }
        } catch (GatewayStoreException e) {
            throw OpenReject.unavailable(GatewayErrorCode.STORE_UNAVAILABLE, e);
        }

        boolean accepted = false;
        try {
            // ---- 企业的板块状态 ----
            if (endpoint.acceptsData() ? !enterprise.acceptsData() : !enterprise.acceptsQueries()) {
                throw OpenReject.of(OpenErrorCode.UPLOAD_SUSPENDED,
                        enterprise.exited() ? "企业已退出或在退出冷静期，不再受理" : OpenErrorCode.UPLOAD_SUSPENDED.message());
            }

            // ---- 行数 ----
            if (endpoint.countsRows()) {
                int rows;
                try {
                    rows = RowCounter.count(body, endpoint.rowsField());
                } catch (RowCounter.MalformedJson e) {
                    throw OpenReject.of(CommonErrorCode.MALFORMED_JSON);
                }
                if (rows > enterprise.batchMaxRows()) {
                    throw OpenReject.of(OpenErrorCode.PAYLOAD_TOO_LARGE,
                            OpenErrorCode.PAYLOAD_TOO_LARGE.message() + "：单次最多 " + enterprise.batchMaxRows() + " 行");
                }
                trace.rowCount = rows < 0 ? null : rows;
            }

            // ---- 进处理方法 ----
            OpenCall call = new OpenCall(caller, body, trace.idempotencyKey, trace.rowCount);
            trace.call = call;
            CachedBodyRequest wrappedRequest = new CachedBodyRequest(request, body);
            call.bind(wrappedRequest);
            ContentCachingResponseWrapper wrappedResponse = new ContentCachingResponseWrapper(response);
            chain.doFilter(wrappedRequest, wrappedResponse);

            int status = wrappedResponse.getStatus();
            byte[] content = wrappedResponse.getContentAsByteArray();
            trace.httpStatus = status;
            accepted = status >= 200 && status < 300;
            if (accepted) {
                trace.resultCode = CommonErrorCode.SUCCESS.code();
                trace.resultMessage = status == HttpServletResponse.SC_ACCEPTED ? "已受理" : "成功";
            } else {
                readResult(content, trace);
            }
            if (idempotencyRedisKey != null && accepted) {
                accepted = remember(idempotencyRedisKey, status, wrappedResponse.getContentType(), content);
            }
            wrappedResponse.copyBodyToResponse();
        } finally {
            if (idempotencyRedisKey != null && !accepted) {
                // 没受理成功：把占位去掉，对方改好以后还能用同一个键重发
                try {
                    store.delete(idempotencyRedisKey);
                } catch (GatewayStoreException e) {
                    log.warn("幂等键的占位没删掉，要等它自己过期");
                }
            }
        }
    }

    /**
     * 依赖的东西不可用时打错误日志。出问题时每个请求都会走到这里，所以同一种原因十秒只打一行，带上这期间一共有多少次。
     * “同一个幂等键还在处理”是对方重复提交得太快，不是平台的故障，不打。
     */
    private void logUnavailable(OpenReject reject, Trace trace) {
        GatewayErrorCode internal = reject.internal();
        if (internal == GatewayErrorCode.IDEMPOTENT_IN_FLIGHT) {
            return;
        }
        long[] state = unavailableLogged.computeIfAbsent(internal, key -> new long[] {0, 0});
        long count;
        synchronized (state) {
            state[1]++;
            long now = System.nanoTime();
            if (state[0] != 0 && now - state[0] < UNAVAILABLE_LOG_INTERVAL_NANOS) {
                return;
            }
            state[0] = now;
            count = state[1];
            state[1] = 0;
        }
        log.error("开放接口暂不可用 internal={}（{}）api={} 这期间共 {} 次", internal.code(), internal.message(),
                trace.endpoint == null ? "" : trace.endpoint.api(), count, reject.getCause());
    }

    private EnterpriseGate.State enterpriseState(long enterpriseId) {
        try {
            return enterprises.of(enterpriseId);
        } catch (DataAccessException e) {
            throw OpenReject.unavailable(GatewayErrorCode.DATABASE_UNAVAILABLE, e);
        }
    }

    private static String requiredHeader(HttpServletRequest request, String name, Pattern format) {
        String value = request.getHeader(name);
        if (value == null || value.isBlank()) {
            throw OpenReject.of(CommonErrorCode.REQUIRED_FIELD_MISSING,
                    CommonErrorCode.REQUIRED_FIELD_MISSING.message() + "：" + name);
        }
        if (!format.matcher(value).matches()) {
            throw OpenReject.of(CommonErrorCode.INVALID_FIELD_FORMAT,
                    CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：" + name);
        }
        return value;
    }

    private long bodyLimit(OpenEndpoint endpoint, ParamSnapshot snapshot) {
        if (endpoint.maxBodyBytes() >= 0) {
            return endpoint.maxBodyBytes();
        }
        return endpoint.acceptsData()
                ? snapshot.intValue(PlatformParams.INGEST_BATCH_MAX_MEGABYTES) * BYTES_PER_MEGABYTE
                : properties.getDefaultMaxBodyBytes();
    }

    /** 读请求体，超过上限就不再读。GET、HEAD、DELETE 按没有请求体算（签名里的摘要是空串的摘要）。 */
    private static byte[] readBody(HttpServletRequest request, long limit) throws IOException {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "DELETE".equals(method)) {
            return new byte[0];
        }
        if (request.getContentLengthLong() > limit) {
            throw tooLarge(limit);
        }
        InputStream in = request.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream(
                (int) Math.min(Math.max(request.getContentLengthLong(), READ_BUFFER_BYTES), limit + 1));
        byte[] buffer = new byte[READ_BUFFER_BYTES];
        int n;
        while ((n = in.read(buffer)) > 0) {
            if (out.size() + n > limit) {
                throw tooLarge(limit);
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static OpenReject tooLarge(long limit) {
        String size = limit % BYTES_PER_MEGABYTE == 0 ? limit / BYTES_PER_MEGABYTE + " MB" : limit + " 字节";
        return OpenReject.of(OpenErrorCode.PAYLOAD_TOO_LARGE,
                OpenErrorCode.PAYLOAD_TOO_LARGE.message() + "：请求体最大 " + size);
    }

    /** 把第一次受理的响应记下来。记不下来（Redis 出错、响应太大）就当没受理过，返回 false。 */
    private boolean remember(String redisKey, int status, String contentType, byte[] content) {
        if (content.length > MAX_STORED_RESPONSE_BYTES) {
            log.warn("受理的响应有 {} 字节，超过了幂等记录的上限，这个幂等键不记", content.length);
            return false;
        }
        Map<String, Object> stored = new LinkedHashMap<>();
        stored.put("status", status);
        stored.put("contentType", contentType);
        stored.put("body", Base64.getEncoder().encodeToString(content));
        try {
            store.put(redisKey, DONE_PREFIX + objectMapper.writeValueAsString(stored),
                    properties.getIdempotency().getRetention());
            return true;
        } catch (GatewayStoreException | IOException e) {
            log.error("第一次受理的响应没记下来，同一个幂等键再来会被当成新的请求", e);
            return false;
        }
    }

    private void replay(HttpServletResponse response, String stored, Trace trace) throws IOException {
        JsonNode node = objectMapper.readTree(stored);
        byte[] content = Base64.getDecoder().decode(node.path("body").asText());
        int status = node.path("status").asInt();
        response.setStatus(status);
        response.setContentType(node.path("contentType").asText(JSON_UTF8));
        response.setContentLength(content.length);
        response.getOutputStream().write(content);
        trace.httpStatus = status;
        trace.resultCode = CommonErrorCode.SUCCESS.code();
        trace.resultMessage = "重复提交，返回第一次受理的结果";
    }

    private void readResult(byte[] content, Trace trace) {
        try {
            JsonNode node = objectMapper.readTree(content);
            trace.resultCode = node.path("code").asInt(CommonErrorCode.INTERNAL_ERROR.code());
            trace.resultMessage = node.path("message").asText("");
        } catch (IOException e) {
            trace.resultCode = CommonErrorCode.INTERNAL_ERROR.code();
            trace.resultMessage = "";
        }
    }

    private void writeError(HttpServletResponse response, ErrorCode errorCode, String message,
            Integer retryAfterSeconds, Trace trace) throws IOException {
        trace.httpStatus = errorCode.httpStatus();
        trace.resultCode = errorCode.code();
        trace.resultMessage = message;
        if (response.isCommitted()) {
            return;
        }
        response.resetBuffer();
        response.setStatus(errorCode.httpStatus());
        response.setContentType(JSON_UTF8);
        if (retryAfterSeconds != null) {
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        }
        response.getOutputStream().write(objectMapper.writeValueAsBytes(ApiResponse.error(errorCode, message)));
    }

    /** 计数、对鉴权类的拒绝打警告日志、交出调用记录。 */
    private void finish(HttpServletRequest request, Trace trace) {
        if (trace.httpStatus == 0) {
            // 处理方法抛了没被统一处理的异常，响应由容器去写
            trace.httpStatus = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
            trace.resultCode = CommonErrorCode.INTERNAL_ERROR.code();
            trace.resultMessage = CommonErrorCode.INTERNAL_ERROR.message();
        }
        meter.call(trace.resultCode);
        AccessCredential credential = trace.credential;
        if (trace.resultCode != 0 && ErrorCategory.of(trace.resultCode) == ErrorCategory.AUTH) {
            log.warn("开放接口鉴权失败 code={} appKey={} from={} api={}", trace.resultCode,
                    credential == null ? "（不认识的应用标识）" : credential.appKey(),
                    clientAddress.remoteAddress(request),
                    trace.endpoint == null ? request.getMethod() : trace.endpoint.api());
        }
        if (credential == null || trace.endpoint == null) {
            // 不知道是哪家企业的调用，进不了按企业分的调用日志
            return;
        }
        if (!trace.verified && !mayLogUnverified(credential.appId())) {
            return;
        }
        try {
            long durationMillis = (System.nanoTime() - trace.startNanos) / 1_000_000;
            callLog.accept(new AccessCallRecord(idGenerator.nextId(), credential.enterpriseId(), credential.env(),
                    credential.appId(), credential.sourceSystem(), clock.now(), trace.endpoint.api(),
                    trace.call != null ? trace.call.batchNo() : trace.idempotencyKey,
                    trace.call != null && trace.call.rowCount() != null ? trace.call.rowCount() : trace.rowCount,
                    trace.httpStatus, trace.resultCode, trace.resultMessage == null ? "" : trace.resultMessage,
                    List.of(), (int) Math.min(Integer.MAX_VALUE, durationMillis),
                    Optional.ofNullable(RequestContext.requestId()).orElse("")));
        } catch (RuntimeException e) {
            // 调用日志记不上不影响已经给出去的结果
            meter.callLogDropped(1);
            log.warn("调用记录没交出去：{}", e.getClass().getSimpleName());
        }
    }

    /** 没通过验签的调用，每个应用每分钟只记有限的几条，防止有人拿别人的应用标识刷日志。 */
    private boolean mayLogUnverified(long appId) {
        long minute = clock.millis() / MILLIS_PER_MINUTE;
        long[] window = unverifiedLogged.compute(appId, (key, old) -> {
            if (old == null || old[0] != minute) {
                return new long[] {minute, 1};
            }
            old[1]++;
            return old;
        });
        if (unverifiedLogged.size() > 10_000) {
            unverifiedLogged.values().removeIf(other -> other[0] != minute);
        }
        return window[1] <= properties.getCallLog().getMaxUnverifiedPerMinute();
    }
}
