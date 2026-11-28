package com.sdp.ports.storage.stub;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.storage.DownloadLink;
import com.sdp.ports.storage.ObjectStoragePort;
import com.sdp.ports.storage.PutObjectCommand;
import com.sdp.ports.storage.StorageCategory;
import com.sdp.ports.storage.StoredObject;
import com.sdp.ports.support.Digests;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.PortArgs;
import com.sdp.ports.support.StubFaults;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 对象存储端口的本地替身：把文件放在本机的一个目录里，不连任何对象存储服务。
 *
 * <p>目录由配置 {@code sdp.ports.object-storage.stub.directory} 指定，默认是系统临时目录下的
 * {@code sdp-stub-object-storage}。几个应用进程指向同一个目录就能互相读到对方写的文件。
 * 目录里每个文件按键的摘要取名（{@code objects/摘要}），元信息放在旁边（{@code meta/摘要.properties}），
 * 所以键写成什么样都不会跑出这个目录。
 *
 * <p>限时下载地址是 {@code sdp-stub-storage:///键?expires=…&sig=…}（失效时间精确到毫秒），浏览器打不开；
 * 需要下载时由业务应用自己提供下载接口，用 {@link #openByLink} 或 {@link #open} 读内容。
 *
 * <p>模拟写入失败：键的最后一段以 {@code stub-fail-} 开头的，保存时报“外部服务暂不可用”；
 * 也可以用 {@link #faults()} 让任意一次调用失败。
 */
public class StubObjectStoragePort implements ObjectStoragePort, LocalStub {

    private static final Logger log = LoggerFactory.getLogger(StubObjectStoragePort.class);

    private static final String LINK_SCHEME = "sdp-stub-storage";
    private static final String LINK_SECRET = "sdp-stub-object-storage-link";

    private final Clock clock;
    private final Path objectsDir;
    private final Path metaDir;
    private final Path tmpDir;
    private final StubFaults faults = new StubFaults();

    public StubObjectStoragePort(Clock clock, Path directory) {
        this.clock = clock;
        this.objectsDir = directory.resolve("objects");
        this.metaDir = directory.resolve("meta");
        this.tmpDir = directory.resolve("tmp");
        try {
            Files.createDirectories(objectsDir);
            Files.createDirectories(metaDir);
            Files.createDirectories(tmpDir);
        } catch (IOException e) {
            throw new IllegalStateException("对象存储替身建不了目录：" + directory, e);
        }
    }

    @Override
    public synchronized StoredObject put(PutObjectCommand command, InputStream content) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        PortArgs.requireNonNull(content, "content");
        Instant now = clock.instant();
        if (command.expireAt() != null && !command.expireAt().isAfter(now)) {
            throw PortArgs.invalid("expireAt");
        }
        String lastSegment = command.objectKey().substring(command.objectKey().lastIndexOf('/') + 1);
        if (lastSegment.startsWith("stub-fail-")) {
            throw new BizException(PortErrorCode.UPSTREAM_UNAVAILABLE);
        }
        String name = fileNameOf(command.objectKey());
        Path tmp = null;
        try {
            tmp = Files.createTempFile(tmpDir, "put-", ".part");
            MessageDigest digest = Digests.newSha256();
            long size = 0;
            try (OutputStream out = Files.newOutputStream(tmp)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = content.read(buffer)) >= 0) {
                    out.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    size += read;
                }
            }
            String sha256 = HexFormat.of().formatHex(digest.digest());

            Optional<StoredObject> existing = readMeta(command.objectKey());
            if (existing.isPresent() && !existing.get().expiredAt(now)) {
                StoredObject current = existing.get();
                boolean same = current.sha256().equals(sha256) && current.category() == command.category()
                        && current.contentType().equals(command.contentType());
                if (!same) {
                    throw new BizException(PortErrorCode.OBJECT_ALREADY_EXISTS);
                }
                return current;
            }

            StoredObject stored = new StoredObject(command.objectKey(), command.category(), command.contentType(),
                    size, sha256, now, command.expireAt());
            Files.move(tmp, objectsDir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            tmp = null;
            writeMeta(name, stored);
            log.info("替身存储：保存文件，种类 {}，{} 字节", stored.category(), stored.size());
            return stored;
        } catch (IOException e) {
            throw new BizException(PortErrorCode.UPSTREAM_UNAVAILABLE, PortErrorCode.UPSTREAM_UNAVAILABLE.message(), e);
        } finally {
            deleteQuietly(tmp);
        }
    }

    @Override
    public synchronized Optional<StoredObject> find(String objectKey) {
        faults.check();
        return readMeta(PortArgs.requireObjectKey(objectKey, "objectKey"));
    }

    @Override
    public synchronized InputStream open(String objectKey) {
        faults.check();
        StoredObject stored = requireReadable(objectKey);
        try {
            return Files.newInputStream(objectsDir.resolve(fileNameOf(stored.objectKey())));
        } catch (IOException e) {
            throw new BizException(PortErrorCode.UPSTREAM_UNAVAILABLE, PortErrorCode.UPSTREAM_UNAVAILABLE.message(), e);
        }
    }

    @Override
    public synchronized DownloadLink createDownloadLink(String objectKey, Duration validFor) {
        faults.check();
        PortArgs.requirePositiveDuration(validFor, "validFor");
        if (validFor.compareTo(MAX_LINK_VALIDITY) > 0) {
            throw PortArgs.invalid("validFor");
        }
        StoredObject stored = requireReadable(objectKey);
        Instant expireAt = clock.instant().plus(validFor);
        if (stored.expireAt() != null && stored.expireAt().isBefore(expireAt)) {
            expireAt = stored.expireAt();
        }
        long expires = expireAt.toEpochMilli();
        URI url = URI.create(LINK_SCHEME + ":///" + stored.objectKey() + "?expires=" + expires + "&sig="
                + sign(stored.objectKey(), expires));
        return new DownloadLink(url, Instant.ofEpochMilli(expires));
    }

    @Override
    public synchronized void delete(String objectKey) {
        faults.check();
        String name = fileNameOf(PortArgs.requireObjectKey(objectKey, "objectKey"));
        deleteQuietly(metaDir.resolve(name + ".properties"));
        deleteQuietly(objectsDir.resolve(name));
    }

    @Override
    public StubFaults faults() {
        return faults;
    }

    // ---------- 以下是替身专有的方法 ----------

    /**
     * 按限时下载地址读文件：地址被改过、过了有效期，报 {@link PortErrorCode#DOWNLOAD_LINK_INVALID}。
     * 业务应用在开发环境自己提供下载接口时用它。
     */
    public synchronized InputStream openByLink(URI url) {
        PortArgs.requireNonNull(url, "url");
        String key = null;
        long expires = -1;
        String signature = null;
        if (LINK_SCHEME.equals(url.getScheme()) && url.getPath() != null && url.getPath().startsWith("/")
                && url.getQuery() != null) {
            key = url.getPath().substring(1);
            for (String pair : url.getQuery().split("&")) {
                if (pair.startsWith("expires=")) {
                    try {
                        expires = Long.parseLong(pair.substring("expires=".length()));
                    } catch (NumberFormatException e) {
                        expires = -1;
                    }
                } else if (pair.startsWith("sig=")) {
                    signature = pair.substring("sig=".length());
                }
            }
        }
        if (key == null || signature == null || expires < 0 || !signature.equals(sign(key, expires))
                || !clock.instant().isBefore(Instant.ofEpochMilli(expires))) {
            throw new BizException(PortErrorCode.DOWNLOAD_LINK_INVALID);
        }
        return open(key);
    }

    private StoredObject requireReadable(String objectKey) {
        StoredObject stored = readMeta(PortArgs.requireObjectKey(objectKey, "objectKey"))
                .orElseThrow(() -> new BizException(PortErrorCode.OBJECT_NOT_FOUND));
        if (stored.expiredAt(clock.instant())) {
            throw new BizException(PortErrorCode.OBJECT_EXPIRED);
        }
        return stored;
    }

    private Optional<StoredObject> readMeta(String objectKey) {
        Path meta = metaDir.resolve(fileNameOf(objectKey) + ".properties");
        if (!Files.exists(meta)) {
            return Optional.empty();
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(meta, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new BizException(PortErrorCode.UPSTREAM_UNAVAILABLE, PortErrorCode.UPSTREAM_UNAVAILABLE.message(), e);
        }
        String expireAt = properties.getProperty("expireAt");
        return Optional.of(new StoredObject(properties.getProperty("objectKey"),
                StorageCategory.valueOf(properties.getProperty("category")),
                properties.getProperty("contentType"),
                Long.parseLong(properties.getProperty("size")),
                properties.getProperty("sha256"),
                Instant.parse(properties.getProperty("storedAt")),
                expireAt == null ? null : Instant.parse(expireAt)));
    }

    private void writeMeta(String name, StoredObject stored) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("objectKey", stored.objectKey());
        properties.setProperty("category", stored.category().name());
        properties.setProperty("contentType", stored.contentType());
        properties.setProperty("size", Long.toString(stored.size()));
        properties.setProperty("sha256", stored.sha256());
        properties.setProperty("storedAt", stored.storedAt().toString());
        if (stored.expireAt() != null) {
            properties.setProperty("expireAt", stored.expireAt().toString());
        }
        Path tmp = Files.createTempFile(tmpDir, "meta-", ".part");
        try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            properties.store(writer, null);
        }
        Files.move(tmp, metaDir.resolve(name + ".properties"), StandardCopyOption.REPLACE_EXISTING);
    }

    private static String fileNameOf(String objectKey) {
        return Digests.sha256Hex(objectKey);
    }

    private static String sign(String objectKey, long expires) {
        return Digests.sha256Hex(LINK_SECRET + "\n" + objectKey + "\n" + expires);
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("替身存储：临时文件没删掉 {}", path.getFileName());
        }
    }
}
