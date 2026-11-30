package com.sdp.enterprise.qualification;

import java.time.LocalDateTime;

/**
 * 厂家上传的一份证明材料的元信息。文件本身在对象存储里。
 *
 * @param objectKey 对象存储里的键。不出现在任何接口的返回里
 */
public record QualificationMaterial(long materialId, long enterpriseId, String fileName, String contentType,
        long sizeBytes, String sha256, String objectKey, long uploadedBy, String uploadedByName,
        LocalDateTime uploadedAt) {
}
