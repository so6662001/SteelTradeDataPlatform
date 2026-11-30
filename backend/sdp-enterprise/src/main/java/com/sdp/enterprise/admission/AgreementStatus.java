package com.sdp.enterprise.admission;

/**
 * 一种协议现行的版本，和一家企业对它的确认情况。
 *
 * @param current 现行版本
 * @param signing 这家企业对现行版本的确认记录；还没有确认是 null（包括确认过旧版本、协议更新以后还没有重新确认）
 */
public record AgreementStatus(AgreementVersion current, AgreementSigning signing) {

    public boolean confirmed() {
        return signing != null;
    }
}
