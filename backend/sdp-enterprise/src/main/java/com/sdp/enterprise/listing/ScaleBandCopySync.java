package com.sdp.enterprise.listing;

import com.sdp.common.params.event.ParamChangeEvent;
import com.sdp.common.params.event.ParamChangeEventType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

/**
 * 什么时候把规模档（非钢材）的分界值抄到副本表：这份规则生效的时候，以及业务后台启动好的时候。
 * 抄不成只打日志，不影响规则的生效和应用的启动；下一次启动或下一次生效会再抄。
 */
public class ScaleBandCopySync {

    private static final Logger log = LoggerFactory.getLogger(ScaleBandCopySync.class);

    private final RuleScaleBandSource source;

    public ScaleBandCopySync(RuleScaleBandSource source) {
        this.source = source;
    }

    @EventListener
    public void onParamChange(ParamChangeEvent event) {
        if (event.type() == ParamChangeEventType.ACTIVATED
                && NonSteelScaleBandChangeType.CODE.equals(event.paramType())) {
            sync("规则生效");
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        sync("应用启动");
    }

    private void sync(String when) {
        try {
            source.sync();
        } catch (RuntimeException e) {
            log.error("{}时没能更新规模档（非钢材）分界值的副本，下游经销端暂时还按旧的分界值显示", when, e);
        }
    }
}
