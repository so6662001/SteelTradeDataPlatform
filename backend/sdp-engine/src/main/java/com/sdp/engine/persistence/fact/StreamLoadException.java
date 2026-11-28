package com.sdp.engine.persistence.fact;

/**
 * 导入失败。提示里只有表名、标签和分析库返回的状态，没有数据内容。
 */
public class StreamLoadException extends RuntimeException {

    private final boolean retryable;

    public StreamLoadException(String message, boolean retryable) {
        this(message, retryable, null);
    }

    public StreamLoadException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    /** 用同一个标签重试有没有意义。网络问题、上一次还在执行是有意义的；数据本身有问题、没有权限是没意义的。 */
    public boolean isRetryable() {
        return retryable;
    }
}
