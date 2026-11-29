package com.sdp.common.app;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/**
 * 六个可部署应用，以及各自能用哪些库。全工程只有这一份。
 *
 * <p>依据 docs/dev/architecture.md 第 2.2 节和第 3.2 节，要和 deploy/init 里的数据库账号授权一致：
 * 这里不允许的库，对应的数据库账号也没有权限。改这张表之前先改架构文档。
 *
 * <p>用在两处：架构测试（编译后检查谁引用了哪个库的访问代码），以及应用启动时的检查
 * （配置了不该用的库就启动失败，见 com.sdp.common.datasource）。
 */
public enum SdpApp {

    GATEWAY("sdp-open-gateway", "gateway", "sdp_gateway", null, SdpDatabase.BIZ),
    PROCESSOR("sdp-processor", "processor", "sdp_processor", null,
            SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.DETAIL),
    AGGREGATOR("sdp-aggregator", "aggregator", "sdp_aggregator", "sdp_fact_writer",
            SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.DETAIL, SdpDatabase.POOL, SdpDatabase.FACT),
    UPSTREAM_API("sdp-upstream-api", "upstream", "sdp_upstream", "sdp_fact_reader",
            SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.POOL, SdpDatabase.FACT),
    DOWNSTREAM_API("sdp-downstream-api", "downstream", "sdp_downstream", null,
            SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.DETAIL),
    BIZ_API("sdp-biz-api", "biz", "sdp_biz", null, SdpDatabase.BIZ, SdpDatabase.AUDIT);

    private final String artifactId;
    private final String packageSegment;
    private final String transactionalAccount;
    private final String factAccount;
    private final Set<SdpDatabase> allowedDatabases;

    SdpApp(String artifactId, String packageSegment, String transactionalAccount, String factAccount,
            SdpDatabase... allowed) {
        this.artifactId = artifactId;
        this.packageSegment = packageSegment;
        this.transactionalAccount = transactionalAccount;
        this.factAccount = factAccount;
        this.allowedDatabases = EnumSet.copyOf(Arrays.asList(allowed));
    }

    /** 应用名，也是 spring.application.name 的取值。 */
    public String artifactId() {
        return artifactId;
    }

    /** 应用自己的代码所在的包是 根包.app.这一段。 */
    public String packageSegment() {
        return packageSegment;
    }

    /** 这个应用在交易库（TiDB）里用的账号。 */
    public String transactionalAccount() {
        return transactionalAccount;
    }

    /** 这个应用在分析库（StarRocks）里用的账号；没有分析库账号的应用返回 null。 */
    public String factAccount() {
        return factAccount;
    }

    public Set<SdpDatabase> allowedDatabases() {
        return allowedDatabases;
    }

    public Set<SdpDatabase> forbiddenDatabases() {
        return EnumSet.complementOf(EnumSet.copyOf(allowedDatabases));
    }

    /**
     * 这个应用的页面接口的地址前缀；没有页面接口的应用返回 null。
     *
     * <p>有页面接口的三个应用在每个请求开始时解析登录态、检查权限（见 com.sdp.common.auth）。
     * 网关用应用密钥验签，数据处理和聚合没有对外的接口，都不接登录。
     */
    public String pageApiPrefix() {
        return switch (this) {
            case UPSTREAM_API -> "/api/upstream/";
            case DOWNSTREAM_API -> "/api/downstream/";
            case BIZ_API -> "/api/biz/";
            default -> null;
        };
    }

    /** 有没有页面接口。 */
    public boolean servesPages() {
        return pageApiPrefix() != null;
    }

    /** 按应用名找，找不到返回 null。 */
    public static SdpApp fromArtifactId(String artifactId) {
        for (SdpApp app : values()) {
            if (app.artifactId.equals(artifactId)) {
                return app;
            }
        }
        return null;
    }
}
