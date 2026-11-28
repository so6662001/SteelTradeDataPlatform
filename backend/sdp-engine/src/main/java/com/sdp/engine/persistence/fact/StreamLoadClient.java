package com.sdp.engine.persistence.fact;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * 用 Stream Load 往事实库导入数据。
 *
 * <ul>
 * <li>一次导入是原子的：要么全部生效，要么全部不生效。有一行不合格整批失败，不会悄悄丢行。</li>
 * <li>每次导入带标签。标签由批次号生成（{@link #label(String, String)}），重试时用同一个标签：
 * 上一次其实已经成功了的，分析库会说“标签已存在”，这里当作成功返回，不会重复导入。
 * 分析库只把标签记住一段时间（默认 3 天），超过以后的重试不再受标签保护；主键表重复导入同样的数据结果不变。</li>
 * <li>同一张表两次导入之间至少隔 minLoadInterval（默认 5 秒），不够就等。这个间隔只管得住本实例，
 * 多个实例往同一张表导入时要靠任务编排错开。</li>
 * </ul>
 *
 * <p>数据用不可见字符分隔（列之间是 0x01，行之间是 0x02），内容里出现这两个字符的直接拒绝。
 * 这个类不把数据内容写进日志和异常。
 */
public final class StreamLoadClient {

    static final char COLUMN_SEPARATOR = '\u0001';
    static final char ROW_DELIMITER = '\u0002';

    private static final Pattern LABEL = Pattern.compile("[-_A-Za-z0-9]{1,128}");
    private static final int MAX_REDIRECTS = 2;

    private final URI baseUri;
    private final String database;
    private final String authorization;
    private final Duration minLoadInterval;
    private final Duration loadTimeout;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final LongSupplier nanoClock;
    private final Sleeper sleeper;
    private final Map<String, TablePace> paces = new ConcurrentHashMap<>();

    public StreamLoadClient(String streamLoadUrl, String database, String username, String password,
            Duration minLoadInterval, Duration loadTimeout) {
        this(streamLoadUrl, database, username, password, minLoadInterval, loadTimeout, System::nanoTime,
                Thread::sleep);
    }

    StreamLoadClient(String streamLoadUrl, String database, String username, String password,
            Duration minLoadInterval, Duration loadTimeout, LongSupplier nanoClock, Sleeper sleeper) {
        String url = streamLoadUrl.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new IllegalArgumentException("Stream Load 的地址要以 http:// 或 https:// 开头");
        }
        this.baseUri = URI.create(url.endsWith("/") ? url.substring(0, url.length() - 1) : url);
        FactTableSpec.requireName(database);
        this.database = database;
        this.authorization = "Basic " + Base64.getEncoder()
                .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
        this.minLoadInterval = minLoadInterval;
        this.loadTimeout = loadTimeout;
        this.nanoClock = nanoClock;
        this.sleeper = sleeper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1).build();
    }

    /** 由表名和批次号生成标签。同一个批次重试时得到同一个标签。 */
    public static String label(String table, String batchNo) {
        String label = "sdp_" + table + "_" + batchNo;
        if (!LABEL.matcher(label).matches()) {
            throw new IllegalArgumentException("批次号只能由字母、数字、下划线、短横线组成，并且不能太长");
        }
        return label;
    }

    /**
     * 导入一批。
     *
     * @param table   表名
     * @param label   标签，用 {@link #label(String, String)} 生成
     * @param columns 数据里各列的名字。主键表要在同一批里既覆盖又删除时，最后一列是 __op（0 覆盖，1 删除）
     * @param data    数据，列之间用 0x01 分隔，行之间用 0x02 分隔，空值写 \N
     * @throws StreamLoadException 导入没有成功
     */
    public StreamLoadResult load(String table, String label, List<String> columns, byte[] data) {
        FactTableSpec.requireName(table);
        if (!LABEL.matcher(label).matches()) {
            throw new IllegalArgumentException("标签不合法");
        }
        TablePace pace = paces.computeIfAbsent(table, t -> new TablePace());
        synchronized (pace) {
            waitForInterval(pace);
            try {
                return send(table, label, columns, data);
            } finally {
                pace.lastFinishedNanos = nanoClock.getAsLong();
                pace.loaded = true;
            }
        }
    }

    private void waitForInterval(TablePace pace) {
        if (!pace.loaded) {
            return;
        }
        long waitNanos = minLoadInterval.toNanos() - (nanoClock.getAsLong() - pace.lastFinishedNanos);
        if (waitNanos > 0) {
            try {
                sleeper.sleep(Math.max(1, waitNanos / 1_000_000));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new StreamLoadException("等待导入间隔时被中断", true, e);
            }
        }
    }

    private StreamLoadResult send(String table, String label, List<String> columns, byte[] data) {
        URI uri = baseUri.resolve("/api/" + database + "/" + table + "/_stream_load");
        HttpResponse<String> response = null;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(loadTimeout.plusSeconds(10))
                    .expectContinue(true)
                    .header("Authorization", authorization)
                    .header("label", label)
                    .header("format", "csv")
                    .header("column_separator", "\\x01")
                    .header("row_delimiter", "\\x02")
                    .header("columns", String.join(",", columns))
                    .header("max_filter_ratio", "0")
                    .header("timeout", String.valueOf(Math.max(1, loadTimeout.toSeconds())))
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(data))
                    .build();
            try {
                response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new StreamLoadException("导入 " + table + " 时连接分析库失败，标签 " + label + "，可以用同一个标签重试",
                        true, e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new StreamLoadException("导入 " + table + " 被中断，标签 " + label, true, e);
            }
            if (response.statusCode() != 307) {
                break;
            }
            // 前端节点会把导入转给某个后端节点。跟过去，带上同样的内容
            String location = response.headers().firstValue("Location").orElse(null);
            if (location == null || hop == MAX_REDIRECTS) {
                throw new StreamLoadException("导入 " + table + " 被分析库反复转向，标签 " + label
                        + "。请检查 Stream Load 的地址是不是本机能连到的", false);
            }
            uri = stripUserInfo(URI.create(location));
        }
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            throw new StreamLoadException("导入 " + table + " 被拒绝：账号或密码不对，或者没有导入的权限", false);
        }
        return interpret(table, label, response);
    }

    private StreamLoadResult interpret(String table, String label, HttpResponse<String> response) {
        JsonNode body;
        try {
            body = objectMapper.readTree(response.body());
        } catch (IOException e) {
            throw new StreamLoadException("导入 " + table + " 的返回看不懂（HTTP " + response.statusCode() + "），标签 "
                    + label + "，可以用同一个标签重试", true);
        }
        String status = body.path("Status").asText("");
        switch (status) {
            case "Success":
                return new StreamLoadResult(label, false, body.path("NumberLoadedRows").asLong(0), false);
            case "Publish Timeout":
                return new StreamLoadResult(label, false, body.path("NumberLoadedRows").asLong(0), true);
            case "Label Already Exists":
                if ("FINISHED".equals(body.path("ExistingJobStatus").asText(""))) {
                    return new StreamLoadResult(label, true, 0, false);
                }
                throw new StreamLoadException("导入 " + table + " 的上一次尝试还没有结束，标签 " + label + "，稍后用同一个标签重试",
                        true);
            default:
                // 分析库的提示里是原因（没有权限、表不存在、有不合格的行等），不含数据内容；有问题的行在它给的另一个地址里，这里不取
                String message = body.path("Message").asText(body.path("msg").asText(""));
                boolean denied = message.toLowerCase().contains("denied");
                throw new StreamLoadException("导入 " + table + " 失败，标签 " + label + "，状态 "
                        + (status.isEmpty() ? "HTTP " + response.statusCode() : status) + "："
                        + (message.length() > 200 ? message.substring(0, 200) : message), !denied && isTransient(message));
        }
    }

    private static boolean isTransient(String message) {
        String lower = message.toLowerCase();
        return lower.contains("timeout") || lower.contains("too many") && lower.contains("txn")
                || lower.contains("try again") || lower.contains("busy");
    }

    private static URI stripUserInfo(URI uri) {
        if (uri.getUserInfo() == null) {
            return uri;
        }
        try {
            return new URI(uri.getScheme(), null, uri.getHost(), uri.getPort(), uri.getPath(), uri.getQuery(), null);
        } catch (java.net.URISyntaxException e) {
            throw new StreamLoadException("分析库给的转向地址不合法", false);
        }
    }

    /** 测试时可以换掉，不用真的等。 */
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private static final class TablePace {
        private boolean loaded;
        private long lastFinishedNanos;
    }
}
