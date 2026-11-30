package com.sdp.enterprise.listing;

import com.sdp.enterprise.listing.persistence.biz.JdbcScaleBandStore;

/**
 * 从业务库里的副本表（listing_scale_band）读现行的规模档（非钢材）分界值；没有行就是默认值。
 * 下游业务服务用它：规则本身（参数中心的规则型变更）下游业务服务的数据库账号读不到。每次按主键读一行，不缓存。
 */
public final class StoredScaleBandSource implements ScaleBandSource {

    private final JdbcScaleBandStore store;

    public StoredScaleBandSource(JdbcScaleBandStore store) {
        this.store = store;
    }

    @Override
    public CurrentScaleBands current() {
        return store.findNonSteel().orElse(CurrentScaleBands.DEFAULT);
    }
}
