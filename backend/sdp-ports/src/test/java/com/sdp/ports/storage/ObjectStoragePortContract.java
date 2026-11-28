package com.sdp.ports.storage;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.Digests;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 对象存储端口的契约测试。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口和时间。
 */
public abstract class ObjectStoragePortContract {

    protected static final byte[] CONTENT = "行号,品类,数量\n1,螺纹钢,***\n".getBytes(StandardCharsets.UTF_8);
    protected static final byte[] OTHER_CONTENT = "另一份内容".getBytes(StandardCharsets.UTF_8);

    protected abstract ObjectStoragePort port();

    protected abstract Instant now();

    protected abstract void letTimePass(Duration duration);

    protected StoredObject put(String key, byte[] content, Instant expireAt) {
        return port().put(new PutObjectCommand(key, StorageCategory.EXPORT_FILE, "text/csv", expireAt),
                new ByteArrayInputStream(content));
    }

    protected byte[] read(String key) throws IOException {
        try (InputStream in = port().open(key)) {
            return in.readAllBytes();
        }
    }

    @Test
    void 保存文件后能查到元信息并读回原样的内容() throws IOException {
        StoredObject stored = put("export/1001/task-1.csv", CONTENT, null);

        assertThat(stored.objectKey()).isEqualTo("export/1001/task-1.csv");
        assertThat(stored.category()).isEqualTo(StorageCategory.EXPORT_FILE);
        assertThat(stored.contentType()).isEqualTo("text/csv");
        assertThat(stored.size()).isEqualTo(CONTENT.length);
        assertThat(stored.sha256()).isEqualTo(Digests.sha256Hex(CONTENT));
        assertThat(stored.storedAt()).isNotNull();
        assertThat(stored.expireAt()).isNull();
        assertThat(port().find("export/1001/task-1.csv")).contains(stored);
        assertThat(read("export/1001/task-1.csv")).isEqualTo(CONTENT);
    }

    @Test
    void 端口读完输入流但不关闭它() {
        class Tracking extends ByteArrayInputStream {
            boolean closed;

            Tracking(byte[] content) {
                super(content);
            }

            @Override
            public void close() {
                closed = true;
            }
        }
        Tracking in = new Tracking(CONTENT);

        port().put(new PutObjectCommand("export/1001/task-1.csv", StorageCategory.EXPORT_FILE, "text/csv", null), in);

        assertThat(in.closed).isFalse();
        assertThat(in.available()).isZero();
    }

    @Test
    void 同一个键同样的内容再存一次返回原来的结果() {
        StoredObject first = put("contract/1001/c-1.pdf", CONTENT, null);
        letTimePass(Duration.ofMinutes(5));

        StoredObject second = put("contract/1001/c-1.pdf", CONTENT, null);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 同一个键内容不同报文件已存在_原文件不被覆盖() throws IOException {
        put("contract/1001/c-1.pdf", CONTENT, null);

        assertFailsWith(PortErrorCode.OBJECT_ALREADY_EXISTS, () -> put("contract/1001/c-1.pdf", OTHER_CONTENT, null));
        assertThat(read("contract/1001/c-1.pdf")).isEqualTo(CONTENT);
    }

    @Test
    void 不存在的文件_查元信息得到空_读和生成下载地址报文件不存在() {
        assertThat(port().find("export/1001/none.csv")).isEmpty();
        assertFailsWith(PortErrorCode.OBJECT_NOT_FOUND, () -> port().open("export/1001/none.csv"));
        assertFailsWith(PortErrorCode.OBJECT_NOT_FOUND,
                () -> port().createDownloadLink("export/1001/none.csv", Duration.ofMinutes(10)));
    }

    @Test
    void 过期之后不能读_不能生成下载地址_元信息还能查到() {
        Instant expireAt = now().plus(Duration.ofDays(7));
        put("export/1001/task-1.csv", CONTENT, expireAt);

        letTimePass(Duration.ofDays(7));

        assertFailsWith(PortErrorCode.OBJECT_EXPIRED, () -> port().open("export/1001/task-1.csv"));
        assertFailsWith(PortErrorCode.OBJECT_EXPIRED,
                () -> port().createDownloadLink("export/1001/task-1.csv", Duration.ofMinutes(10)));
        StoredObject meta = port().find("export/1001/task-1.csv").orElseThrow();
        assertThat(meta.expireAt()).isEqualTo(expireAt);
        assertThat(meta.expiredAt(now())).isTrue();
    }

    @Test
    void 过期之前可以读() throws IOException {
        put("export/1001/task-1.csv", CONTENT, now().plus(Duration.ofDays(7)));

        letTimePass(Duration.ofDays(7).minusSeconds(1));

        assertThat(read("export/1001/task-1.csv")).isEqualTo(CONTENT);
    }

    @Test
    void 过期时间已经过去的保存请求被拒绝() {
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> put("export/1001/task-1.csv", CONTENT, now().minusSeconds(1)));
    }

    @Test
    void 生成限时下载地址_失效时间是现在加有效期() {
        put("export/1001/task-1.csv", CONTENT, null);

        DownloadLink link = port().createDownloadLink("export/1001/task-1.csv", Duration.ofMinutes(10));

        assertThat(link.url()).isNotNull();
        assertThat(link.expireAt()).isEqualTo(now().plus(Duration.ofMinutes(10)));
    }

    @Test
    void 下载地址的失效时间不超过文件自己的过期时间() {
        Instant expireAt = now().plus(Duration.ofMinutes(5));
        put("export/1001/task-1.csv", CONTENT, expireAt);

        DownloadLink link = port().createDownloadLink("export/1001/task-1.csv", Duration.ofHours(1));

        assertThat(link.expireAt()).isEqualTo(expireAt);
    }

    @Test
    void 下载地址的有效期必须大于零且不超过二十四小时() {
        put("export/1001/task-1.csv", CONTENT, null);

        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> port().createDownloadLink("export/1001/task-1.csv", Duration.ZERO));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> port().createDownloadLink("export/1001/task-1.csv", Duration.ofHours(24).plusSeconds(1)));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING,
                () -> port().createDownloadLink("export/1001/task-1.csv", null));
        assertThat(port().createDownloadLink("export/1001/task-1.csv", Duration.ofHours(24)).expireAt())
                .isEqualTo(now().plus(Duration.ofHours(24)));
    }

    @Test
    void 下载地址的文字描述里不带地址本身() {
        put("export/1001/task-1.csv", CONTENT, null);

        DownloadLink link = port().createDownloadLink("export/1001/task-1.csv", Duration.ofMinutes(10));

        assertThat(link.toString()).doesNotContain(link.url().toString());
    }

    @Test
    void 删除之后查不到_删除是幂等的_删不存在的文件不报错() {
        put("export/1001/task-1.csv", CONTENT, null);

        port().delete("export/1001/task-1.csv");
        port().delete("export/1001/task-1.csv");
        port().delete("export/1001/never-existed.csv");

        assertThat(port().find("export/1001/task-1.csv")).isEmpty();
        assertFailsWith(PortErrorCode.OBJECT_NOT_FOUND, () -> port().open("export/1001/task-1.csv"));
    }

    @Test
    void 删除之后可以用同一个键存新的内容() throws IOException {
        put("export/1001/task-1.csv", CONTENT, null);
        port().delete("export/1001/task-1.csv");

        put("export/1001/task-1.csv", OTHER_CONTENT, null);

        assertThat(read("export/1001/task-1.csv")).isEqualTo(OTHER_CONTENT);
    }

    @Test
    void 不同的键互不影响() throws IOException {
        put("export/1001/task-1.csv", CONTENT, null);
        put("export/1002/task-1.csv", OTHER_CONTENT, null);

        assertThat(read("export/1001/task-1.csv")).isEqualTo(CONTENT);
        assertThat(read("export/1002/task-1.csv")).isEqualTo(OTHER_CONTENT);
    }

    @Test
    void 可以保存空文件() throws IOException {
        StoredObject stored = put("export/1001/empty.csv", new byte[0], null);

        assertThat(stored.size()).isZero();
        assertThat(read("export/1001/empty.csv")).isEmpty();
    }

    @Test
    void 想跳出目录或格式不对的键被拒绝() {
        for (String bad : new String[] {"../secret", "export/../../etc/passwd", "/absolute/path", "export//double",
                "export/.hidden", "export/with space.csv", "export\\windows", "export/"}) {
            assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> put(bad, CONTENT, null));
            assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> port().find(bad));
            assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> port().open(bad));
            assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> port().delete(bad));
        }
    }

    @Test
    void 缺少必填项的请求被拒绝() {
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> put(null, CONTENT, null));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING,
                () -> new PutObjectCommand("export/1001/a.csv", null, "text/csv", null));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING,
                () -> new PutObjectCommand("export/1001/a.csv", StorageCategory.EXPORT_FILE, " ", null));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().put(
                new PutObjectCommand("export/1001/a.csv", StorageCategory.EXPORT_FILE, "text/csv", null), null));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().put(null,
                new ByteArrayInputStream(CONTENT)));
    }
}
