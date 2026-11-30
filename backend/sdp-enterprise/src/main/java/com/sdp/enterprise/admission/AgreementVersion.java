package com.sdp.enterprise.admission;

import java.time.LocalDateTime;

/**
 * 一种协议的一个版本（表 agreement_version 的一行）。
 *
 * @param contentUrl    协议正文放在哪里；没有登记是 null
 * @param contentSha256 协议正文的摘要；没有登记是 null
 * @param effectiveAt   从什么时候起生效
 */
public record AgreementVersion(AgreementType agreementType, String version, String title, String contentUrl,
        String contentSha256, LocalDateTime effectiveAt) {
}
