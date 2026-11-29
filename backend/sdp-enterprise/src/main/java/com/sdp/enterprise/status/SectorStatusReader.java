package com.sdp.enterprise.status;

import java.util.Optional;

/**
 * 只读地取一家下游企业现在的板块状态。只要配置了业务库就有，不依赖审计和企业认证端口，
 * 所以只读业务库的应用（开放接入网关）也能用它：它只读 enterprise_downstream_status 一张表，按主键点查。
 *
 * <p>要缓存的一方按 {@link DownstreamStatus#statusVersion()} 判断手里的是不是旧的。
 */
public interface SectorStatusReader {

    /** 这家企业没有下游身份（没有进过板块）时为空。 */
    Optional<DownstreamStatus> find(long enterpriseId);

    /** 上传接口现在收不收这家企业的数据。没有板块状态的企业不收。 */
    default boolean uploadAccepted(long enterpriseId) {
        return find(enterpriseId).map(status -> status.status().uploadAccepted()).orElse(false);
    }
}
