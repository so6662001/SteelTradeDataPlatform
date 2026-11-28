package com.sdp.common.id;

/**
 * 暂时生成不了标识：机器号租不到或续不上，或者本机的时钟往回拨得太多。
 * 这时宁可失败，也不生成可能重复的标识。
 */
public class IdGenerationException extends RuntimeException {

    public IdGenerationException(String message) {
        super(message);
    }

    public IdGenerationException(String message, Throwable cause) {
        super(message, cause);
    }
}
