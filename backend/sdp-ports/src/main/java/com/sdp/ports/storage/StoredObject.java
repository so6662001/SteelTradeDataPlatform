package com.sdp.ports.storage;

import java.time.Instant;

/**
 * 一个已保存文件的元信息。
 *
 * @param objectKey   键
 * @param category    种类
 * @param contentType 内容类型
 * @param size        字节数
 * @param sha256      内容的 SHA-256 摘要，十六进制
 * @param storedAt    保存时间
 * @param expireAt    过期时间；不过期的为 null
 */
public record StoredObject(String objectKey, StorageCategory category, String contentType, long size, String sha256,
                           Instant storedAt, Instant expireAt) {

    /** 在 now 这个时刻是否已经过期。 */
    public boolean expiredAt(Instant now) {
        return expireAt != null && !now.isBefore(expireAt);
    }
}
