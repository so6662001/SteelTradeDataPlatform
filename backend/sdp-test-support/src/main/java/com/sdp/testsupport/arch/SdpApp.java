package com.sdp.testsupport.arch;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/**
 * 六个可部署应用，以及各自能用哪些库。
 *
 * <p>依据 docs/dev/architecture.md 第 2.2 节和第 3.2 节，要和 deploy/init 里的数据库账号授权一致：
 * 这里不允许的库，对应的数据库账号也没有权限。改这张表之前先改架构文档。
 */
public enum SdpApp {

    GATEWAY("sdp-open-gateway", "gateway", SdpDatabase.BIZ),
    PROCESSOR("sdp-processor", "processor", SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.DETAIL),
    AGGREGATOR("sdp-aggregator", "aggregator",
            SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.DETAIL, SdpDatabase.POOL, SdpDatabase.FACT),
    UPSTREAM_API("sdp-upstream-api", "upstream",
            SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.POOL, SdpDatabase.FACT),
    DOWNSTREAM_API("sdp-downstream-api", "downstream", SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.DETAIL),
    BIZ_API("sdp-biz-api", "biz", SdpDatabase.BIZ, SdpDatabase.AUDIT);

    private final String artifactId;
    private final String packageSegment;
    private final Set<SdpDatabase> allowedDatabases;

    SdpApp(String artifactId, String packageSegment, SdpDatabase... allowed) {
        this.artifactId = artifactId;
        this.packageSegment = packageSegment;
        this.allowedDatabases = EnumSet.copyOf(Arrays.asList(allowed));
    }

    public String artifactId() {
        return artifactId;
    }

    /** 应用自己的代码所在的包是 根包.app.这一段。 */
    public String packageSegment() {
        return packageSegment;
    }

    public Set<SdpDatabase> allowedDatabases() {
        return allowedDatabases;
    }

    public Set<SdpDatabase> forbiddenDatabases() {
        return EnumSet.complementOf(EnumSet.copyOf(allowedDatabases));
    }
}
