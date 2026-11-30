package com.sdp.enterprise.admission;

import java.time.LocalDateTime;

/**
 * 一条协议签署记录（表 agreement_signing 的一行）：哪家企业、谁、什么时候在线确认了哪种协议的哪个版本。
 */
public record AgreementSigning(long signingId, long enterpriseId, AgreementType agreementType,
        String agreementVersion, long signerUserId, String signerName, LocalDateTime signedAt) {
}
