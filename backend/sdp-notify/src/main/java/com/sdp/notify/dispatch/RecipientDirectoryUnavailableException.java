package com.sdp.notify.dispatch;

/**
 * 现在查不了账号目录：应用没有配置账号目录端口，或者货袋子那边暂时不可用。
 * 这种情况不是事件本身有问题，投递会一直等到查得了为止，不会因为试的次数多了就放弃。
 */
public class RecipientDirectoryUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RecipientDirectoryUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
