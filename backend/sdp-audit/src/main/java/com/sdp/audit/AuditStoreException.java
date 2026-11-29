package com.sdp.audit;

/**
 * 审计行没有写进审计库。
 *
 * <p>故意不带原始异常：数据库驱动的报错里有时会带上被拒绝的那段内容（比如“某一列的值不合法”后面跟着值的开头），
 * 把它串进日志就等于把审计内容打进了应用日志。这里只留异常的类名、数据库的错误号和状态码，够排查用。
 */
public class AuditStoreException extends RuntimeException {

    private final boolean duplicateKey;

    public AuditStoreException(boolean duplicateKey, String safeDescription) {
        super(safeDescription);
        this.duplicateKey = duplicateKey;
    }

    /** 是不是主键冲突：重试一批不确定有没有写进去的行时，冲突说明上一次其实写进去了。 */
    public boolean duplicateKey() {
        return duplicateKey;
    }
}
