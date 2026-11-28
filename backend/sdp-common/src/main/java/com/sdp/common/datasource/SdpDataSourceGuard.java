package com.sdp.common.datasource;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 应用启动时检查数据源的配置。这是访问边界的第二道闸（第一道是架构测试，第三道是数据库账号授权）：
 * 应用配置了它不该用的库，或者用的不是它自己的账号（包括管理员、迁移账号），直接启动失败。
 *
 * <p>“哪个应用能用哪个库”取自 {@link SdpApp}，依据 docs/dev/architecture.md 第 2.2 节和第 3.2 节。
 */
public final class SdpDataSourceGuard {

    /** 应用运行时不许用的账号：管理员，以及只给迁移用的账号（只有它能建表改表）。 */
    private static final Set<String> FORBIDDEN_ACCOUNTS = Set.of("root", "sdp_migrator", "xxl_job");

    private static final Pattern JDBC_URL = Pattern.compile("^jdbc:mysql://[^/?]+/([A-Za-z0-9_]+)(\\?.*)?$");

    private SdpDataSourceGuard() {
    }

    /**
     * @param applicationName spring.application.name
     * @param configured      sdp.datasource 下配置了的各项，键是库名那一段
     */
    public static void check(String applicationName, Map<String, SdpDataSourceSettings> configured) {
        if (configured.isEmpty()) {
            return;
        }
        SdpApp app = SdpApp.fromArtifactId(applicationName);
        if (app == null) {
            throw new SdpDataSourceConfigException("应用名 " + applicationName + " 不在六个应用之内，不能配置数据源。"
                    + "请检查 spring.application.name");
        }
        for (Map.Entry<String, SdpDataSourceSettings> entry : configured.entrySet()) {
            String key = SdpDataSources.PROPERTY_PREFIX + "." + entry.getKey();
            SdpDatabase database = SdpDatabase.fromSegment(entry.getKey());
            if (database == null) {
                throw new SdpDataSourceConfigException("不认识的数据源 " + key + "。只能是 biz、audit、detail、pool、fact");
            }
            if (!app.allowedDatabases().contains(database)) {
                throw new SdpDataSourceConfigException(app.artifactId() + " 不允许使用" + database.displayName()
                        + "，但配置了 " + key + "。各应用能用哪些库见 docs/dev/architecture.md 第 2.2 节");
            }
            SdpDataSourceSettings settings = entry.getValue();
            if (!settings.hasUrl()) {
                continue;
            }
            checkAccount(key, app, database, settings);
            checkUrl(key, database, settings.getUrl());
        }
    }

    private static void checkAccount(String key, SdpApp app, SdpDatabase database, SdpDataSourceSettings settings) {
        String username = settings.getUsername();
        if (username == null || username.isBlank()) {
            throw new SdpDataSourceConfigException(key + ".username 没有配置");
        }
        if (FORBIDDEN_ACCOUNTS.contains(username.toLowerCase(Locale.ROOT))) {
            throw new SdpDataSourceConfigException(key + " 用的是账号 " + username
                    + "。应用只能用自己的账号，不能用管理员账号和迁移账号");
        }
        String expected = database.inTransactionalDatabase() ? app.transactionalAccount() : app.factAccount();
        if (!username.equals(expected)) {
            throw new SdpDataSourceConfigException(key + " 用的是账号 " + username + "。" + app.artifactId() + " 连"
                    + database.displayName() + "只能用它自己的账号 " + expected
                    + "（docs/dev/architecture.md 第 3.2 节）");
        }
        if (settings.getPassword() == null || settings.getPassword().isBlank()) {
            throw new SdpDataSourceConfigException(key + ".password 没有配置。密码从环境变量给，不写在配置文件里");
        }
    }

    private static void checkUrl(String key, SdpDatabase database, String url) {
        Matcher matcher = JDBC_URL.matcher(url.trim());
        if (!matcher.matches()) {
            throw new SdpDataSourceConfigException(key + ".url 的格式不对，应当是 jdbc:mysql://主机:端口/"
                    + database.schema() + "（两套数据库都走 MySQL 协议）");
        }
        if (!database.schema().equals(matcher.group(1))) {
            throw new SdpDataSourceConfigException(key + ".url 连的库是 " + matcher.group(1) + "，应当是 "
                    + database.schema());
        }
    }
}
