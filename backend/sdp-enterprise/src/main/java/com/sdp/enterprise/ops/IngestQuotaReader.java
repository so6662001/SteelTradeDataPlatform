package com.sdp.enterprise.ops;

import com.sdp.enterprise.ops.persistence.biz.JdbcIngestQuotaStore;
import java.util.function.Supplier;

/**
 * 读一家企业现在生效的限流配额。给开放接入网关受理上传时用（真正限流是网关的事，M2），运营后台显示配额也用它。
 *
 * <p>只读：一次按企业标识的主键点查，加上参数中心的平台默认值（走参数中心的进程内缓存）。不检查权限、不留痕：
 * 调用的一方是系统自己，企业标识由它从已经验过的请求里取。没有这家企业的行就是全部跟随默认值，
 * 这里不判断企业存不存在、是什么状态（那是 SectorStatusReader 的事）。
 */
public class IngestQuotaReader {

    private final JdbcIngestQuotaStore quotas;
    private final Supplier<IngestQuotaDefaults> defaults;

    public IngestQuotaReader(JdbcIngestQuotaStore quotas, Supplier<IngestQuotaDefaults> defaults) {
        this.quotas = quotas;
        this.defaults = defaults;
    }

    public IngestQuota quotaOf(long enterpriseId) {
        return IngestQuota.of(enterpriseId, quotas.find(enterpriseId).orElse(null), defaults.get());
    }

    /** 此刻的平台默认值。 */
    public IngestQuotaDefaults defaults() {
        return defaults.get();
    }
}
