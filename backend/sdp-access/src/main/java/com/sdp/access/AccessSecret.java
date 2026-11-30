package com.sdp.access;

import java.time.LocalDateTime;

/**
 * 一把密钥能给人看的部分：编号、末四位、有效期、状态。没有明文，也没有密文。
 *
 * @param secretId  密钥编号（雪花）。审计里只记它
 * @param appId     属于哪个应用
 * @param seq       这个应用的第几把密钥，从 1 起
 * @param status    状态
 * @param tail      明文的末四位，页面上显示成“sk_live_••••7f3a”
 * @param expiresAt 有效期到什么时候（不含这一刻）
 * @param retireAt  并行期里的旧密钥什么时候失效；现行的密钥为空
 * @param createdAt 生成时间
 */
public record AccessSecret(long secretId, long appId, int seq, AccessSecretStatus status, String tail,
                           LocalDateTime expiresAt, LocalDateTime retireAt, LocalDateTime createdAt) {

    /** 这一刻还能不能用来验签：没失效、没过有效期、并行期没到。应用停没停用另外看应用的状态。 */
    public boolean usableAt(LocalDateTime now) {
        if (status == AccessSecretStatus.RETIRED || !now.isBefore(expiresAt)) {
            return false;
        }
        return retireAt == null || now.isBefore(retireAt);
    }
}
