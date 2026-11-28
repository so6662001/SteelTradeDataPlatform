package com.sdp.engine.persistence.fact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * 导入客户端和攒批在各种返回下的行为。分析库用本机的一个假服务代替，只为了造出真的分析库不容易造出来的情况
 * （上一次还在执行、转向、超时）；正常的导入在 StreamLoadIT 里连真的 StarRocks 测。
 */
@ExtendWith(OutputCaptureExtension.class)
class StreamLoadClientTest {

    private static final FactTableSpec SPEC = FactTableSpec.primaryKeyTable("it_t", List.of("biz_date", "id"),
            List.of("qty", "note")).deleteFiller("qty", 0);

    private record Received(String path, String label, String columns, String authorization, String separator,
            String rowDelimiter, String maxFilterRatio, String body) {
    }

    private HttpServer server;
    private final List<Received> received = new ArrayList<>();
    private volatile Function<Integer, String> responder = n -> success(1);
    private final AtomicInteger calls = new AtomicInteger();

    private static String success(int rows) {
        return "{\"Status\":\"Success\",\"Message\":\"OK\",\"NumberLoadedRows\":" + rows + "}";
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        synchronized (received) {
            received.add(new Received(exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("label"), exchange.getRequestHeaders().getFirst("columns"),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("column_separator"),
                    exchange.getRequestHeaders().getFirst("row_delimiter"),
                    exchange.getRequestHeaders().getFirst("max_filter_ratio"), body));
        }
        String response = responder.apply(calls.incrementAndGet());
        if (response.startsWith("REDIRECT ")) {
            exchange.getResponseHeaders().add("Location", response.substring(9));
            exchange.sendResponseHeaders(307, -1);
        } else if (response.startsWith("STATUS ")) {
            exchange.sendResponseHeaders(Integer.parseInt(response.substring(7)), -1);
        } else {
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private StreamLoadClient client() {
        return new StreamLoadClient(url(), "sdp_fact", "sdp_fact_writer", "Secret_Pw_1", Duration.ZERO,
                Duration.ofSeconds(10));
    }

    private static byte[] oneRow() {
        return "2026-11-28\u00011\u00011.5\u0001x\u0002".getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void 请求带着标签_列名_分隔符_账号_并且不允许丢行() {
        StreamLoadResult result = client().load("it_t", "sdp_it_t_1", List.of("biz_date", "id", "qty", "note"), oneRow());

        assertThat(result).isEqualTo(new StreamLoadResult("sdp_it_t_1", false, 1, false));
        Received request = received.get(0);
        assertThat(request.path()).isEqualTo("/api/sdp_fact/it_t/_stream_load");
        assertThat(request.label()).isEqualTo("sdp_it_t_1");
        assertThat(request.columns()).isEqualTo("biz_date,id,qty,note");
        assertThat(request.separator()).isEqualTo("\\x01");
        assertThat(request.rowDelimiter()).isEqualTo("\\x02");
        assertThat(request.maxFilterRatio()).isEqualTo("0");
        assertThat(request.authorization()).isEqualTo("Basic "
                + Base64.getEncoder().encodeToString("sdp_fact_writer:Secret_Pw_1".getBytes(StandardCharsets.UTF_8)));
        assertThat(request.body()).isEqualTo(new String(oneRow(), StandardCharsets.UTF_8));
    }

    @Test
    void 标签已存在并且上一次已经成功_当作成功_不重复导入() {
        responder = n -> "{\"Status\":\"Label Already Exists\",\"ExistingJobStatus\":\"FINISHED\",\"Message\":\"x\"}";
        StreamLoadResult result = client().load("it_t", "sdp_it_t_1", SPEC.columns(), oneRow());
        assertThat(result.alreadyLoaded()).isTrue();
        assertThat(result.loadedRows()).isZero();
    }

    @Test
    void 标签已存在但上一次还在执行_报可以重试的错() {
        responder = n -> "{\"Status\":\"Label Already Exists\",\"ExistingJobStatus\":\"RUNNING\",\"Message\":\"x\"}";
        assertThatThrownBy(() -> client().load("it_t", "sdp_it_t_1", SPEC.columns(), oneRow()))
                .isInstanceOfSatisfying(StreamLoadException.class, e -> assertThat(e.isRetryable()).isTrue());
    }

    @Test
    void 已经提交但还没来得及可见_算成功_带上标记() {
        responder = n -> "{\"Status\":\"Publish Timeout\",\"Message\":\"x\",\"NumberLoadedRows\":7}";
        StreamLoadResult result = client().load("it_t", "sdp_it_t_1", SPEC.columns(), oneRow());
        assertThat(result.publishPending()).isTrue();
        assertThat(result.loadedRows()).isEqualTo(7);
    }

    @Test
    void 数据有问题的失败不值得重试_超时值得重试() {
        responder = n -> "{\"Status\":\"Fail\",\"Message\":\"too many filtered rows\"}";
        assertThatThrownBy(() -> client().load("it_t", "sdp_it_t_1", SPEC.columns(), oneRow()))
                .isInstanceOfSatisfying(StreamLoadException.class, e -> {
                    assertThat(e.isRetryable()).isFalse();
                    assertThat(e.getMessage()).contains("it_t").contains("sdp_it_t_1").contains("too many filtered rows");
                });
        responder = n -> "{\"Status\":\"Fail\",\"Message\":\"wait txn commit timeout\"}";
        assertThatThrownBy(() -> client().load("it_t", "sdp_it_t_2", SPEC.columns(), oneRow()))
                .isInstanceOfSatisfying(StreamLoadException.class, e -> assertThat(e.isRetryable()).isTrue());
    }

    @Test
    void 返回的不是预期的格式_报可以重试的错() {
        responder = n -> "<html>502</html>";
        assertThatThrownBy(() -> client().load("it_t", "sdp_it_t_1", SPEC.columns(), oneRow()))
                .isInstanceOfSatisfying(StreamLoadException.class, e -> assertThat(e.isRetryable()).isTrue());
    }

    @Test
    void 账号被拒绝_不值得重试() {
        responder = n -> "STATUS 401";
        assertThatThrownBy(() -> client().load("it_t", "sdp_it_t_1", SPEC.columns(), oneRow()))
                .isInstanceOfSatisfying(StreamLoadException.class, e -> assertThat(e.isRetryable()).isFalse());
    }

    @Test
    void 连不上_报可以重试的错() {
        StreamLoadClient unreachable = new StreamLoadClient("http://127.0.0.1:1", "sdp_fact", "u", "p", Duration.ZERO,
                Duration.ofSeconds(2));
        assertThatThrownBy(() -> unreachable.load("it_t", "sdp_it_t_1", SPEC.columns(), oneRow()))
                .isInstanceOfSatisfying(StreamLoadException.class, e -> assertThat(e.isRetryable()).isTrue());
    }

    @Test
    void 前端节点把导入转给后端节点_跟过去_带着同样的内容和账号() {
        responder = n -> n == 1 ? "REDIRECT " + url() + "/api/sdp_fact/it_t/_stream_load?be=1" : success(1);
        StreamLoadResult result = client().load("it_t", "sdp_it_t_1", SPEC.columns(), oneRow());
        assertThat(result.loadedRows()).isEqualTo(1);
        assertThat(received).hasSize(2);
        assertThat(received.get(1).authorization()).isEqualTo(received.get(0).authorization());
        assertThat(received.get(1).label()).isEqualTo("sdp_it_t_1");
        assertThat(received.get(1).body()).isEqualTo(new String(oneRow(), StandardCharsets.UTF_8));
    }

    @Test
    void 一直转向_放弃并报错() {
        responder = n -> "REDIRECT " + url() + "/api/sdp_fact/it_t/_stream_load";
        assertThatThrownBy(() -> client().load("it_t", "sdp_it_t_1", SPEC.columns(), oneRow()))
                .isInstanceOf(StreamLoadException.class).hasMessageContaining("转向");
        assertThat(received).hasSize(3);
    }

    @Test
    void 表名和标签不合法_不发请求() {
        assertThatThrownBy(() -> client().load("it_t/../x", "sdp_1", SPEC.columns(), oneRow()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client().load("it_t", "bad label", SPEC.columns(), oneRow()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(received).isEmpty();
    }

    @Test
    void 同一张表两次导入之间不到最小间隔就等_不同的表互不影响_第一次不等() {
        AtomicLong nanos = new AtomicLong(1_000_000_000_000L);
        List<Long> slept = new ArrayList<>();
        StreamLoadClient paced = new StreamLoadClient(url(), "sdp_fact", "u", "p", Duration.ofSeconds(5),
                Duration.ofSeconds(10), nanos::get, millis -> {
                    slept.add(millis);
                    nanos.addAndGet(millis * 1_000_000);
                });
        paced.load("it_a", "sdp_it_a_1", SPEC.columns(), oneRow());
        assertThat(slept).isEmpty();

        nanos.addAndGet(Duration.ofSeconds(2).toNanos());
        paced.load("it_a", "sdp_it_a_2", SPEC.columns(), oneRow());
        assertThat(slept).containsExactly(3000L);

        paced.load("it_b", "sdp_it_b_1", SPEC.columns(), oneRow());
        assertThat(slept).containsExactly(3000L);

        nanos.addAndGet(Duration.ofSeconds(6).toNanos());
        paced.load("it_a", "sdp_it_a_3", SPEC.columns(), oneRow());
        assertThat(slept).containsExactly(3000L);
    }

    // ------------------------------------------------------------ 攒批

    private StreamLoadBatcher batcher(int maxRows, AtomicLong nanos) {
        AtomicInteger batchNo = new AtomicInteger(100);
        return new StreamLoadBatcher(client(), SPEC, () -> String.valueOf(batchNo.incrementAndGet()), maxRows,
                Duration.ofSeconds(10), nanos::get);
    }

    @Test
    void 攒批_按行数自动导入_按时间由调用方定时触发() {
        AtomicLong nanos = new AtomicLong();
        StreamLoadBatcher batcher = batcher(3, nanos);
        batcher.upsert(LocalDate.of(2026, 11, 28), 1L, 1, "a");
        batcher.upsert(LocalDate.of(2026, 11, 28), 2L, 1, "b");
        assertThat(received).isEmpty();
        batcher.upsert(LocalDate.of(2026, 11, 28), 3L, 1, "c");
        assertThat(received).hasSize(1);

        batcher.upsert(LocalDate.of(2026, 11, 28), 4L, 1, "d");
        nanos.addAndGet(Duration.ofSeconds(9).toNanos());
        batcher.flushIfDue();
        assertThat(received).hasSize(1);
        nanos.addAndGet(Duration.ofSeconds(1).toNanos());
        batcher.flushIfDue();
        assertThat(received).hasSize(2);
        assertThat(received.get(1).label()).isEqualTo("sdp_it_t_102");
        assertThat(batcher.pendingRows()).isZero();
        batcher.flushIfDue();
        assertThat(received).hasSize(2);
    }

    @Test
    void 攒批_数据的格式_最后一列是操作_删除行用占位值() {
        StreamLoadBatcher batcher = batcher(100, new AtomicLong());
        batcher.upsert(LocalDate.of(2026, 11, 28), 1L, new BigDecimal("1E+3"), "甲");
        batcher.upsert(LocalDate.of(2026, 11, 28), 2L, 2.5, null);
        batcher.delete(LocalDate.of(2026, 11, 28), 3L);
        batcher.flush();

        Received request = received.get(0);
        assertThat(request.columns()).isEqualTo("biz_date,id,qty,note,__op");
        assertThat(request.body()).isEqualTo("2026-11-28\u00011\u00011000\u0001甲\u00010\u0002"
                + "2026-11-28\u00012\u00012.5\u0001\\N\u00010\u0002"
                + "2026-11-28\u00013\u00010\u0001\\N\u00011\u0002");
    }

    @Test
    void 攒批_同一个主键只保留最后一次操作() {
        StreamLoadBatcher batcher = batcher(100, new AtomicLong());
        LocalDate day = LocalDate.of(2026, 11, 28);
        batcher.upsert(day, 1L, 1, "第一次");
        batcher.upsert(day, 2L, 1, "别的行");
        batcher.delete(day, 1L);
        batcher.upsert(day, 1L, 3, "最后一次");
        batcher.flush();
        assertThat(received.get(0).body()).isEqualTo("2026-11-28\u00012\u00011\u0001别的行\u00010\u0002"
                + "2026-11-28\u00011\u00013\u0001最后一次\u00010\u0002");
    }

    @Test
    void 攒批_导入失败时这一批留着_下次用同一个标签重试_后面的批不越过它() {
        responder = n -> n <= 2 ? "{\"Status\":\"Fail\",\"Message\":\"wait txn commit timeout\"}" : success(1);
        StreamLoadBatcher batcher = batcher(100, new AtomicLong());
        LocalDate day = LocalDate.of(2026, 11, 28);
        batcher.upsert(day, 1L, 1, "第一批");
        assertThatThrownBy(batcher::flush).isInstanceOf(StreamLoadException.class);
        assertThat(batcher.pendingRows()).isEqualTo(1);

        // 失败以后又来了新的行：进下一批
        batcher.upsert(day, 2L, 1, "第二批");
        assertThatThrownBy(batcher::flushIfDue).isInstanceOf(StreamLoadException.class);
        assertThat(batcher.pendingRows()).isEqualTo(2);

        assertThat(batcher.flush()).isEqualTo(2);
        assertThat(batcher.pendingRows()).isZero();
        assertThat(received).extracting(Received::label)
                .containsExactly("sdp_it_t_101", "sdp_it_t_101", "sdp_it_t_101", "sdp_it_t_102");
        assertThat(received.get(2).body()).isEqualTo(received.get(0).body()).contains("第一批").doesNotContain("第二批");
        assertThat(received.get(3).body()).contains("第二批");
    }

    @Test
    void 攒批_值的写法() {
        StreamLoadBatcher batcher = new StreamLoadBatcher(client(),
                FactTableSpec.primaryKeyTable("it_t", List.of("id"), List.of("a", "b", "c", "d")), () -> "1", 10,
                Duration.ofSeconds(1));
        batcher.upsert(1L, LocalDateTime.of(2026, 11, 28, 9, 5, 7, 120_000_000), true, new BigDecimal("0.10"), -3);
        batcher.flush();
        assertThat(received.get(0).body())
                .isEqualTo("1\u00012026-11-28 09:05:07.120\u00011\u00010.10\u0001-3\u00010\u0002");
    }

    @Test
    void 攒批_不合法的行直接拒绝_提示里不带内容() {
        StreamLoadBatcher batcher = batcher(100, new AtomicLong());
        LocalDate day = LocalDate.of(2026, 11, 28);
        assertThatThrownBy(() -> batcher.upsert(day, 1L, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> batcher.delete(day)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> batcher.upsert(day, null, 1, "x")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("主键");
        assertThatThrownBy(() -> batcher.upsert(day, 1L, 1, "机密\u0001内容"))
                .isInstanceOf(IllegalArgumentException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("机密"));
        assertThatThrownBy(() -> batcher.upsert(day, 1L, 1, "\\N")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> batcher.upsert(day, 1L, new Object(), "x")).isInstanceOf(IllegalArgumentException.class);
        assertThat(batcher.pendingRows()).isZero();
    }

    @Test
    void 日志和异常里没有数据内容和密码(CapturedOutput output) {
        responder = n -> "{\"Status\":\"Fail\",\"Message\":\"too many filtered rows\"}";
        StreamLoadBatcher batcher = batcher(100, new AtomicLong());
        batcher.upsert(LocalDate.of(2026, 11, 28), 1L, new BigDecimal("987654.321"), "某某钢铁有限公司");
        StringBuilder thrown = new StringBuilder();
        try {
            batcher.flush();
        } catch (StreamLoadException e) {
            for (Throwable t = e; t != null; t = t.getCause()) {
                thrown.append(t);
            }
        }
        assertThat(thrown).isNotEmpty();
        assertThat(output.getAll() + thrown).doesNotContain("987654.321").doesNotContain("某某钢铁")
                .doesNotContain("Secret_Pw_1");
    }

    @Test
    void 表的描述_列名要合法_占位值只能给非主键列() {
        assertThatThrownBy(() -> FactTableSpec.primaryKeyTable("T", List.of("id"), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FactTableSpec.primaryKeyTable("t", List.of(), List.of("a")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FactTableSpec.primaryKeyTable("t", List.of("id"), List.of("a b")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SPEC.deleteFiller("id", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(SPEC.columns()).containsExactly("biz_date", "id", "qty", "note");
    }
}
