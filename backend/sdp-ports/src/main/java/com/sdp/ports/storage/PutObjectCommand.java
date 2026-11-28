package com.sdp.ports.storage;

import com.sdp.ports.support.PortArgs;
import java.time.Instant;

/**
 * 保存一个文件。
 *
 * @param objectKey   键，由业务模块按“种类/企业/编号”这样的层次自己定
 * @param category    文件的种类
 * @param contentType 内容类型，例如 application/pdf
 * @param expireAt    过期时间；不过期的为 null。导出文件按保留期设（建议值 7 天）
 */
public record PutObjectCommand(String objectKey, StorageCategory category, String contentType, Instant expireAt) {

    public PutObjectCommand {
        objectKey = PortArgs.requireObjectKey(objectKey, "objectKey");
        PortArgs.requireNonNull(category, "category");
        contentType = PortArgs.requireText(contentType, "contentType");
    }
}
