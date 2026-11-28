package com.sdp.ports.storage;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.storage.stub.StubObjectStoragePort;
import com.sdp.ports.support.MutableClock;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 本地替身通过对象存储端口的契约测试；另外测替身自己的行为（本地目录、伪下载地址、故障注入）。
 */
class StubObjectStoragePortTest extends ObjectStoragePortContract {

    @TempDir
    Path directory;

    private final MutableClock clock = MutableClock.atFixedStart();
    private StubObjectStoragePort stub;

    @BeforeEach
    void 建替身() {
        stub = new StubObjectStoragePort(clock, directory);
    }

    @Override
    protected ObjectStoragePort port() {
        return stub;
    }

    @Override
    protected Instant now() {
        return clock.instant();
    }

    @Override
    protected void letTimePass(Duration duration) {
        clock.advance(duration);
    }

    private List<Path> filesUnder(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).toList();
        }
    }

    @Test
    void 文件都落在配置的目录里_文件名不带键的原文() throws IOException {
        put("export/1001/task-1.csv", CONTENT, null);

        List<Path> files = filesUnder(directory);
        assertThat(files).hasSize(2);
        assertThat(files).allSatisfy(file -> {
            assertThat(file.toAbsolutePath().normalize()).startsWith(directory.toAbsolutePath().normalize());
            assertThat(file.getFileName().toString()).doesNotContain("task-1");
        });
    }

    @Test
    void 指向同一个目录的另一个替身实例能读到文件() throws IOException {
        put("contract/1001/c-1.pdf", CONTENT, null);
        StubObjectStoragePort another = new StubObjectStoragePort(clock, directory);

        assertThat(another.find("contract/1001/c-1.pdf")).isPresent();
        try (InputStream in = another.open("contract/1001/c-1.pdf")) {
            assertThat(in.readAllBytes()).isEqualTo(CONTENT);
        }
    }

    @Test
    void 下载地址是浏览器打不开的伪地址_用替身的方法能按地址读到内容() throws IOException {
        put("export/1001/task-1.csv", CONTENT, null);

        DownloadLink link = stub.createDownloadLink("export/1001/task-1.csv", Duration.ofMinutes(10));

        assertThat(link.url().getScheme()).isEqualTo("sdp-stub-storage");
        try (InputStream in = stub.openByLink(link.url())) {
            assertThat(in.readAllBytes()).isEqualTo(CONTENT);
        }
    }

    @Test
    void 下载地址过了有效期就失效() {
        put("export/1001/task-1.csv", CONTENT, null);
        DownloadLink link = stub.createDownloadLink("export/1001/task-1.csv", Duration.ofMinutes(10));

        clock.advance(Duration.ofMinutes(10));

        assertFailsWith(PortErrorCode.DOWNLOAD_LINK_INVALID, () -> stub.openByLink(link.url()));
    }

    @Test
    void 被改过的下载地址无效() {
        put("export/1001/task-1.csv", CONTENT, null);
        put("export/1002/task-9.csv", OTHER_CONTENT, null);
        String genuine = stub.createDownloadLink("export/1001/task-1.csv", Duration.ofMinutes(10)).url().toString();

        assertFailsWith(PortErrorCode.DOWNLOAD_LINK_INVALID,
                () -> stub.openByLink(URI.create(genuine.replace("export/1001/task-1.csv", "export/1002/task-9.csv"))));
        assertFailsWith(PortErrorCode.DOWNLOAD_LINK_INVALID,
                () -> stub.openByLink(URI.create(genuine.replaceFirst("expires=\\d+", "expires=99999999999999"))));
        assertFailsWith(PortErrorCode.DOWNLOAD_LINK_INVALID,
                () -> stub.openByLink(URI.create(genuine.substring(0, genuine.indexOf("&sig=")))));
        assertFailsWith(PortErrorCode.DOWNLOAD_LINK_INVALID,
                () -> stub.openByLink(URI.create("https://example.invalid/export/1001/task-1.csv?expires=1&sig=x")));
    }

    @Test
    void 文件删除后原来的下载地址读不到() {
        put("export/1001/task-1.csv", CONTENT, null);
        DownloadLink link = stub.createDownloadLink("export/1001/task-1.csv", Duration.ofMinutes(10));

        stub.delete("export/1001/task-1.csv");

        assertFailsWith(PortErrorCode.OBJECT_NOT_FOUND, () -> stub.openByLink(link.url()));
    }

    @Test
    void 过期的文件可以被同一个键的新文件替换() throws IOException {
        put("export/1001/task-1.csv", CONTENT, now().plus(Duration.ofDays(1)));
        clock.advance(Duration.ofDays(2));

        StoredObject replaced = put("export/1001/task-1.csv", OTHER_CONTENT, null);

        assertThat(replaced.size()).isEqualTo(OTHER_CONTENT.length);
        assertThat(read("export/1001/task-1.csv")).isEqualTo(OTHER_CONTENT);
    }

    @Test
    void 键的最后一段以stub_fail开头时保存失败_不留下文件() throws IOException {
        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, () -> put("export/1001/stub-fail-1.csv", CONTENT, null));

        assertThat(stub.find("export/1001/stub-fail-1.csv")).isEmpty();
        assertThat(filesUnder(directory)).isEmpty();
    }

    @Test
    void 内容不同被拒绝时不留下临时文件() throws IOException {
        put("contract/1001/c-1.pdf", CONTENT, null);

        assertFailsWith(PortErrorCode.OBJECT_ALREADY_EXISTS, () -> put("contract/1001/c-1.pdf", OTHER_CONTENT, null));

        assertThat(filesUnder(directory)).hasSize(2);
    }

    @Test
    void 故障注入让下一次调用报外部服务不可用_之后恢复正常() throws IOException {
        stub.faults().unavailableOnce();

        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, () -> put("export/1001/task-1.csv", CONTENT, null));
        put("export/1001/task-1.csv", CONTENT, null);
        assertThat(read("export/1001/task-1.csv")).isEqualTo(CONTENT);
    }
}
