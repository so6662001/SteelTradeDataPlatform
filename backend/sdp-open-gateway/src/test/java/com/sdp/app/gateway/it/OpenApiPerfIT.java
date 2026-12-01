package com.sdp.app.gateway.it;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessEnv;
import com.sdp.app.gateway.it.GatewayItData.App;
import com.sdp.app.gateway.it.ItHttp.Reply;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 性能自检：受理响应的 P99 不超过 1 秒（performance.md 第 2.1 节）。
 *
 * <p>办法：把网关真的起起来（默认的缓存设置，只读账号连 TiDB，真的 Redis 和 RocketMQ），几个客户端线程各用一家企业的一个应用，
 * 一个请求一条新连接，签好名发过去，量“开始连接到读完应答”的时间。三种请求：连通性检查；上传 1000 行（约 60 KB）；
 * 上传接近 5 MB（1000 行，每行带一段说明）。上传走的是测试里的示例接口（{@link ItOpenController#upload}），
 * 网关做的事和正式的上传接口一样：验签、防重放、限流、幂等、企业状态、数行数、写消息队列。
 *
 * <p>每次构建都跑一遍小的（默认 4 个线程，各种请求一两百次），守着“不超过 1 秒”这条线；
 * 要留证据时用系统属性把量调大：-Dsdp.gateway.perf.clients=16 -Dsdp.gateway.perf.requests=2000 -Dsdp.gateway.perf.big=80
 * （大报文最多 4 个线程同时发）。
 * 结果写到 target/gateway-perf-report.txt。量出来的时间含客户端在同一台机器上算签名、抢处理器的影响，偏保守。
 *
 * <p>往共用环境里放的东西：企业 9635300 至 9635399 的应用、密钥、板块状态、配额；Redis 里 it:gw:perf: 下的键；
 * 三个 IT_GW_PERF_ 开头的主题（里面的消息随主题一起删）。结束时都删掉。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(ItOpenController.class)
class OpenApiPerfIT {

    private static final long FIRST = 9_635_300L;
    private static final String PING = "/openapi/v1/ping";
    private static final String UPLOAD = "/openapi/v1/it/upload";
    private static final long BUDGET_MILLIS = 1_000;
    private static final int CLIENTS = Integer.getInteger("sdp.gateway.perf.clients", 4);
    private static final int REQUESTS = Integer.getInteger("sdp.gateway.perf.requests", 200);
    private static final int BIG_REQUESTS = Integer.getInteger("sdp.gateway.perf.big", 12);
    private static final int BIG_CLIENTS = 4;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final List<String> REPORT = new ArrayList<>();

    private static GatewayItStack stack;

    @LocalServerPort
    private int port;

    @Autowired
    private ItOpenController controller;

    @BeforeAll
    static void prepare() {
        if (CLIENTS < 1 || CLIENTS > 64) {
            throw new IllegalArgumentException("客户端线程数要在 1 到 64 之间");
        }
        stack = new GatewayItStack("PERF", FIRST, FIRST + 99);
    }

    @AfterAll
    static void cleanUp() throws IOException {
        try {
            if (!REPORT.isEmpty()) {
                Path target = Path.of("target");
                Files.createDirectories(target);
                Files.write(target.resolve("gateway-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
            }
        } finally {
            if (stack != null) {
                try {
                    stack.data().deleteOwnRows();
                    assertThat(stack.data().ownRows()).as("测试企业的行删干净了").isZero();
                } finally {
                    stack.close();
                }
            }
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        stack.register(registry);
    }

    /** 一种请求量出来的结果。 */
    private record Measured(String name, int requests, int threads, long[] sortedMicros,
                            Map<Integer, Integer> statuses, double seconds) {

        double millisAt(double quantile) {
            int index = (int) Math.ceil(quantile * sortedMicros.length) - 1;
            return sortedMicros[Math.max(0, index)] / 1000.0;
        }

        double maxMillis() {
            return sortedMicros[sortedMicros.length - 1] / 1000.0;
        }

        String line() {
            return String.format("%s：%d 次，%d 个线程，用时 %.1f 秒（每秒 %.0f 次）；P50 %.1f 毫秒，P95 %.1f 毫秒，"
                            + "P99 %.1f 毫秒，最慢 %.1f 毫秒；HTTP 状态 %s",
                    name, requests, threads, seconds, requests / seconds, millisAt(0.50), millisAt(0.95),
                    millisAt(0.99), maxMillis(), statuses);
        }
    }

    private static String token(int length) {
        String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder out = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            out.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return out.toString();
    }

    /** 一批明细行。remarkLength 大于 0 时每行带一段这么长的说明，用来把请求体撑大。 */
    private static byte[] rows(int count, int remarkLength) {
        StringBuilder json = new StringBuilder("{\"rows\":[");
        for (int i = 0; i < count; i++) {
            json.append(i == 0 ? "" : ",").append("{\"lineNo\":").append(i + 1)
                    .append(",\"docNo\":\"XS202612").append(String.format("%06d", i))
                    .append("\",\"productName\":\"螺纹钢\",\"spec\":\"HRB400E\",\"qty\":").append(1 + i % 60)
                    .append(".5");
            if (remarkLength > 0) {
                // 说明是随机的字母数字，压缩不了多少：写进消息队列的那条消息和真的大报文差不多大
                json.append(",\"remark\":\"").append(token(remarkLength)).append('"');
            }
            json.append('}');
        }
        return json.append("]}").toString().getBytes(StandardCharsets.UTF_8);
    }

    private Reply send(App app, String method, String path, byte[] body, boolean idempotent) {
        Map<String, String> headers = new LinkedHashMap<>(
                app.sign(method, path, body, System.currentTimeMillis(), token(24)));
        headers.put("Host", GatewayItStack.PROD_HOST);
        if (idempotent) {
            headers.put("X-Idempotency-Key", "P-" + token(24));
        }
        return ItHttp.send(port, method, path, headers, body, false);
    }

    /** 每个线程用自己的应用，一共发 requests 次，量每一次的时间。 */
    private Measured measure(String name, List<App> apps, int requests, String method, String path, byte[] body,
            boolean idempotent) throws InterruptedException {
        long[] micros = new long[requests];
        AtomicInteger next = new AtomicInteger();
        Map<Integer, Integer> statuses = new ConcurrentHashMap<>();
        List<Throwable> failures = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(apps.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            for (App app : apps) {
                pool.execute(() -> {
                    try {
                        start.await();
                        for (int i = next.getAndIncrement(); i < requests; i = next.getAndIncrement()) {
                            long begin = System.nanoTime();
                            Reply reply = send(app, method, path, body, idempotent);
                            micros[i] = (System.nanoTime() - begin) / 1000;
                            statuses.merge(reply.status(), 1, Integer::sum);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (RuntimeException e) {
                        synchronized (failures) {
                            failures.add(e);
                        }
                    }
                });
            }
            long begin = System.nanoTime();
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(10, TimeUnit.MINUTES)).as(name + " 十分钟内跑完").isTrue();
            double seconds = (System.nanoTime() - begin) / 1e9;
            assertThat(failures).as(name + " 没有发不出去的请求").isEmpty();
            Arrays.sort(micros);
            return new Measured(name, requests, apps.size(), micros, new TreeMap<>(statuses), seconds);
        } finally {
            pool.shutdownNow();
        }
    }

    private static String machine() {
        String load = "读不到";
        String available = "读不到";
        try {
            load = Files.readString(Path.of("/proc/loadavg")).trim();
            for (String line : Files.readAllLines(Path.of("/proc/meminfo"))) {
                if (line.startsWith("MemAvailable:")) {
                    available = Long.parseLong(line.replaceAll("[^0-9]", "")) / 1024 + " MB";
                }
            }
        } catch (IOException | RuntimeException e) {
            // 不是 Linux 或者读不了 /proc：报告里照实写“读不到”，不影响量时间
            load = load + "（" + e.getClass().getSimpleName() + "）";
        }
        return "处理器 " + Runtime.getRuntime().availableProcessors() + " 个；负载（/proc/loadavg）" + load
                + "；可用内存 " + available;
    }

    @Test
    void 受理响应的P99不超过一秒() throws Exception {
        List<App> apps = new ArrayList<>();
        for (int i = 0; i < CLIENTS; i++) {
            long enterpriseId = FIRST + i;
            stack.data().status(enterpriseId, "NORMAL");
            // 限流放开到每分钟 60 万次：这里量的是受理要多久，不是限流
            stack.data().quota(enterpriseId, 600_000, null);
            apps.add(stack.data().app(enterpriseId, AccessEnv.PROD));
        }
        byte[] thousandRows = rows(1000, 0);
        byte[] nearLimit = rows(1000, 4_900);
        assertThat(nearLimit.length).as("大报文接近 5 MB 的上限").isBetween(4_800_000, 5 * 1024 * 1024);

        // 预热：每个应用先调几次，让类加载、连接池、应用凭证的缓存都就位
        for (App app : apps) {
            for (int i = 0; i < 5; i++) {
                assertThat(send(app, "GET", PING, null, false).status()).isEqualTo(200);
                assertThat(send(app, "POST", UPLOAD, thousandRows, true).status()).isEqualTo(202);
            }
        }
        int acceptedBefore = controller.accepted();
        String machineBefore = machine();

        Measured ping = measure("连通性检查", apps, REQUESTS, "GET", PING, null, false);
        Measured upload = measure("上传 1000 行（" + thousandRows.length / 1024 + " KB）", apps, REQUESTS, "POST", UPLOAD,
                thousandRows, true);
        // 大报文最多 4 个线程同时发：测试进程只有 512 MB，客户端和网关又在同一个进程里，再多会先把内存用完
        List<App> bigApps = apps.subList(0, Math.min(apps.size(), BIG_CLIENTS));
        Measured big = measure("上传 1000 行、接近上限（" + nearLimit.length / 1024 + " KB）", bigApps, BIG_REQUESTS,
                "POST", UPLOAD, nearLimit, true);

        REPORT.add("开放接入网关 受理响应的性能自检 " + OffsetDateTime.now().withNano(0));
        REPORT.add("办法：起真的网关（默认的缓存设置、只读账号连测试环境的 TiDB、真的 Redis 和 RocketMQ），"
                + "客户端线程各用一家企业的一个应用，一个请求一条新连接，量从开始连接到读完应答的时间；"
                + "客户端和网关在同一台机器上");
        REPORT.add("开始时的机器：" + machineBefore);
        REPORT.add("结束时的机器：" + machine());
        REPORT.add(ping.line());
        REPORT.add(upload.line());
        REPORT.add(big.line());
        REPORT.add("预算：受理响应 P99 不超过 " + BUDGET_MILLIS + " 毫秒");

        assertThat(ping.statuses()).as(ping.line()).containsOnlyKeys(200);
        assertThat(upload.statuses()).as(upload.line()).containsOnlyKeys(202);
        assertThat(big.statuses()).as(big.line()).containsOnlyKeys(202);
        assertThat(controller.accepted() - acceptedBefore).as("每一次上传都进了处理方法、写了消息队列")
                .isEqualTo(REQUESTS + BIG_REQUESTS);
        assertThat(ping.millisAt(0.99)).as(ping.line()).isLessThanOrEqualTo(BUDGET_MILLIS);
        assertThat(upload.millisAt(0.99)).as(upload.line()).isLessThanOrEqualTo(BUDGET_MILLIS);
        assertThat(big.millisAt(0.99)).as(big.line()).isLessThanOrEqualTo(BUDGET_MILLIS);
    }
}
