package com.sdp.enterprise.listing;

import com.sdp.common.params.EffectiveContentReader;
import com.sdp.common.params.SingleObjectChangeType;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.listing.persistence.biz.JdbcScaleBandStore;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 直接读规则（参数中心里 {@link NonSteelScaleBandChangeType} 此刻生效的版本）的规模档来源，业务后台用它。
 * 从来没有生效过的版本就是默认值。
 *
 * <p>{@link #sync()} 把现行的分界值抄到副本表里给下游业务服务读：规则生效时抄一次，业务后台启动时再抄一次
 * （补上生效那一刻进程刚好停了的情况）。副本和规则一样时不写。
 */
public final class RuleScaleBandSource implements ScaleBandSource {

    private static final Logger log = LoggerFactory.getLogger(RuleScaleBandSource.class);

    private final EffectiveContentReader rules;
    private final JdbcScaleBandStore store;
    private final Clock clock;

    public RuleScaleBandSource(EffectiveContentReader rules, JdbcScaleBandStore store, Clock clock) {
        this.rules = rules;
        this.store = store;
        this.clock = clock;
    }

    @Override
    public CurrentScaleBands current() {
        return rules.current(NonSteelScaleBandChangeType.CODE, SingleObjectChangeType.OBJECT_KEY)
                .map(content -> new CurrentScaleBands(NonSteelScaleBands.parse(content.value()),
                        content.versionNo(), content.effectiveFrom()))
                .orElse(CurrentScaleBands.DEFAULT);
    }

    /**
     * 把现行的分界值抄到副本表。
     *
     * @return 这一次有没有写
     */
    public boolean sync() {
        CurrentScaleBands current = current();
        CurrentScaleBands copy = store.findNonSteel().orElse(CurrentScaleBands.DEFAULT);
        if (copy.versionNo() == current.versionNo() && copy.bands().equals(current.bands())) {
            return false;
        }
        store.saveNonSteel(current, EnterpriseTime.now(clock));
        log.info("规模档（非钢材）分界值的副本已更新到第 {} 个生效版本：{}", current.versionNo(),
                current.bands().canonical());
        return true;
    }
}
