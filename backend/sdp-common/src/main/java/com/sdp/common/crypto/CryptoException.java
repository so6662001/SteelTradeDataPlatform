package com.sdp.common.crypto;

/**
 * 加密、解密失败。提示和原因里都不带明文、密钥、密文的内容。
 */
public class CryptoException extends RuntimeException {

    public CryptoException(String message) {
        super(message);
    }

    public CryptoException(String message, Throwable cause) {
        super(message, cause);
    }
}
