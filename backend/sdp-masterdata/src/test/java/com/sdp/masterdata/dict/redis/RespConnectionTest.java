package com.sdp.masterdata.dict.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 自己写的最小 Redis 客户端：协议读得对不对，连接断了、超时了怎么办。对面是测试里起的一个假服务（本机的一个端口），
 * 照写好的剧本回字节。连真的 Redis 的在 RedisDictSharedCacheIT。
 */
class RespConnectionTest {

    private ServerSocket server;
    private Thread acceptor;
    /** 每条连接进来以后要回的东西，一条命令回一段；用完了就把连接关掉。 */
    private final List<List<String>> scripts = new CopyOnWriteArrayList<>();
    private final List<String> received = new CopyOnWriteArrayList<>();
    private final AtomicInteger accepted = new AtomicInteger();

    @BeforeEach
    void startServer() throws IOException {
        server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
        acceptor = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    int index = accepted.getAndIncrement();
                    List<String> replies = index < scripts.size() ? scripts.get(index) : List.of();
                    InputStream in = socket.getInputStream();
                    OutputStream out = socket.getOutputStream();
                    for (String reply : replies) {
                        String command = readCommand(in);
                        if (command == null) {
                            break;
                        }
                        received.add(command);
                        if ("<挂住>".equals(reply)) {
                            Thread.sleep(2_000);
                            break;
                        }
                        out.write(reply.getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    }
                } catch (IOException | InterruptedException e) {
                    // 测试结束关掉了
                }
            }
        }, "fake-redis");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @AfterEach
    void stopServer() throws IOException {
        server.close();
        acceptor.interrupt();
    }

    /** 读一条命令，还原成用空格隔开的文字。 */
    private static String readCommand(InputStream in) throws IOException {
        String head = readLine(in);
        if (head == null) {
            return null;
        }
        int count = Integer.parseInt(head.substring(1));
        List<String> args = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int length = Integer.parseInt(readLine(in).substring(1));
            args.add(new String(in.readNBytes(length), StandardCharsets.UTF_8));
            in.readNBytes(2);
        }
        return String.join(" ", args);
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\r') {
                in.read();
                return line.toString(StandardCharsets.UTF_8);
            }
            line.write(b);
        }
        return null;
    }

    private RespConnection connect() throws IOException {
        return new RespConnection("127.0.0.1", server.getLocalPort(), 500, 300);
    }

    private RedisDictSharedCache.Settings settings(String password, int database) {
        return new RedisDictSharedCache.Settings("127.0.0.1", server.getLocalPort(), null, password, database,
                Duration.ofMillis(300));
    }

    @Test
    void 五种回复都读得对() throws IOException {
        String chinese = "{\"name\":\"建筑钢材\"}";
        scripts.add(List.of("+OK\r\n", ":42\r\n", "$" + chinese.getBytes(StandardCharsets.UTF_8).length + "\r\n"
                + chinese + "\r\n", "$-1\r\n", "*3\r\n$1\r\na\r\n:7\r\n*1\r\n$0\r\n\r\n", "*-1\r\n"));

        try (RespConnection connection = connect()) {
            assertThat(connection.call("SET", "k", "值 带空格")).isEqualTo("OK");
            assertThat(connection.call("DEL", "k")).isEqualTo(42L);
            assertThat(connection.call("GET", "k")).as("长度按字节算，中文不会读错位").isEqualTo(chinese);
            assertThat(connection.call("GET", "none")).isNull();
            assertThat(connection.call("KEYS", "*")).isEqualTo(List.of("a", 7L, List.of("")));
            assertThat(connection.call("KEYS", "x")).isNull();
        }
        assertThat(received).containsExactly("SET k 值 带空格", "DEL k", "GET k", "GET none", "KEYS *", "KEYS x");
    }

    @Test
    void 很长的值分几次到也读得全() throws IOException {
        String big = "字典".repeat(200_000);
        scripts.add(List.of("$" + big.getBytes(StandardCharsets.UTF_8).length + "\r\n" + big + "\r\n", "+PONG\r\n"));

        try (RespConnection connection = connect()) {
            assertThat(connection.call("GET", "big")).isEqualTo(big);
            assertThat(connection.call("PING")).as("读完一个大的，后面的回复没有错位").isEqualTo("PONG");
        }
    }

    @Test
    void 对面回的是错误_抛出来_连接还能接着用() throws IOException {
        scripts.add(List.of("-OOM command not allowed when used memory > 'maxmemory'.\r\n", "+PONG\r\n"));

        try (RespConnection connection = connect()) {
            assertThatThrownBy(() -> connection.call("SET", "k", "v")).isInstanceOf(RedisReplyException.class)
                    .hasMessageStartingWith("OOM");
            assertThat(connection.call("PING")).isEqualTo("PONG");
        }
    }

    @Test
    void 对面把连接关了_回复不完整_读不懂_都是输入输出错误() throws IOException {
        scripts.add(List.of());
        scripts.add(List.of("$10\r\nabc"));
        scripts.add(List.of("?what\r\n"));
        scripts.add(List.of("$abc\r\n"));

        for (int i = 0; i < 4; i++) {
            try (RespConnection connection = connect()) {
                assertThatThrownBy(() -> connection.call("GET", "k")).as("第 " + (i + 1) + " 种")
                        .isInstanceOf(IOException.class);
            }
        }
    }

    @Test
    void 对面不回_等到超时就放弃() throws IOException {
        scripts.add(List.of("<挂住>"));

        try (RespConnection connection = connect()) {
            long start = System.nanoTime();
            assertThatThrownBy(() -> connection.call("GET", "k")).isInstanceOf(SocketTimeoutException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1500));
        }
    }

    @Test
    void 连不上_报错里有地址_没有密码() throws IOException {
        int port = server.getLocalPort();
        server.close();
        RedisDictSharedCache cache = new RedisDictSharedCache(new RedisDictSharedCache.Settings("127.0.0.1", port,
                null, "secret-of-test", 0, Duration.ofMillis(300)));

        assertThatThrownBy(() -> cache.get("k")).isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("127.0.0.1:" + port)
                .satisfies(e -> assertThat(e.toString() + e.getCause()).doesNotContain("secret-of-test"));
        assertThat(cache.toString() + new RedisDictSharedCache.Settings("h", 1, "u", "secret-of-test", 0,
                Duration.ofSeconds(1))).doesNotContain("secret-of-test");
    }

    @Test
    void 新连接先认证再选库_用完的连接留着下次用() {
        scripts.add(List.of("+OK\r\n", "+OK\r\n", "$1\r\nv\r\n", "$-1\r\n", "+OK\r\n"));

        try (RedisDictSharedCache cache = new RedisDictSharedCache(settings("pw-for-test", 2))) {
            assertThat(cache.get("a")).contains("v");
            assertThat(cache.get("b")).isEmpty();
            cache.put("c", "值", Duration.ofSeconds(90));
        }

        assertThat(received).containsExactly("AUTH pw-for-test", "SELECT 2", "GET a", "GET b", "SET c 值 PX 90000");
        assertThat(accepted.get()).as("三条命令用的是同一条连接").isEqualTo(1);
    }

    @Test
    void 留着的连接被对面关了_换一条新的再试一次() {
        scripts.add(List.of("$1\r\n1\r\n"));
        scripts.add(List.of("$1\r\n2\r\n"));

        try (RedisDictSharedCache cache = new RedisDictSharedCache(settings(null, 0))) {
            assertThat(cache.get("a")).contains("1");
            // 第一条连接的剧本用完了，对面已经关掉；这一次先在旧连接上失败，再换新连接
            assertThat(cache.get("a")).contains("2");
        }
        assertThat(accepted.get()).isEqualTo(2);
    }

    @Test
    void 新连接上还是失败_抛出去_不无限重试() {
        scripts.add(List.of("$1\r\n1\r\n"));

        try (RedisDictSharedCache cache = new RedisDictSharedCache(settings(null, 0))) {
            assertThat(cache.get("a")).contains("1");
            assertThatThrownBy(() -> cache.get("a")).isInstanceOf(UncheckedIOException.class);
        }
        assertThat(accepted.get()).as("旧连接一次，新连接一次，没有第三次").isEqualTo(2);
    }

    @Test
    void 密码不对_认证被拒绝_抛出来() {
        scripts.add(List.of("-WRONGPASS invalid username-password pair or user is disabled.\r\n"));

        try (RedisDictSharedCache cache = new RedisDictSharedCache(settings("wrong", 0))) {
            assertThatThrownBy(() -> cache.get("a")).isInstanceOf(RedisReplyException.class)
                    .hasMessageStartingWith("WRONGPASS");
        }
    }

    @Test
    void 地址要写成主机加端口() {
        RedisDictSharedCache.Settings settings = RedisDictSharedCache.Settings.of("redis.internal:6380", "", "", 0,
                Duration.ofMillis(500));
        assertThat(settings.host()).isEqualTo("redis.internal");
        assertThat(settings.port()).isEqualTo(6380);

        for (String bad : new String[] {"redis.internal", ":6379", "host:port", "", "host:0", "host:70000"}) {
            assertThatThrownBy(() -> RedisDictSharedCache.Settings.of(bad, null, null, 0, Duration.ofMillis(500)))
                    .as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> RedisDictSharedCache.Settings.of(null, null, null, 0, Duration.ofMillis(500)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
