package com.sdp.enterprise.admission;

/**
 * 一条签署记录，加上它签的是不是这种协议的现行版本。
 */
public record SigningView(AgreementSigning signing, boolean current) {
}
