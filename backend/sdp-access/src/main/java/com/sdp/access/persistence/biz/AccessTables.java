package com.sdp.access.persistence.biz;

/**
 * 这个模块三张表的名字。正式运行用 {@link #DEFAULT}；表名可以换只是为了集成测试用临时表（it_acc_ 开头）。
 *
 * @param app    接入应用
 * @param secret 应用的密钥
 * @param log    调用日志
 */
public record AccessTables(String app, String secret, String log) {

    public static final AccessTables DEFAULT = new AccessTables(JdbcAccessAppStore.DEFAULT_APP,
            JdbcAccessSecretStore.DEFAULT_SECRET, JdbcAccessCallLogStore.DEFAULT_LOG);

    public AccessTables {
        for (String table : new String[] {app, secret, log}) {
            if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("表名不合法");
            }
        }
    }

    /** 给每张表的名字前面加一段，例如 it_acc_x_。 */
    public static AccessTables withPrefix(String prefix) {
        return new AccessTables(prefix + DEFAULT.app, prefix + DEFAULT.secret, prefix + DEFAULT.log);
    }
}
