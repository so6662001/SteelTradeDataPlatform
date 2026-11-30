package com.sdp.masterdata.dimension;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;

/**
 * 把统计维度、分段与取值表的领域事件写进日志。现在没有别的地方听这些事件（见 {@link DimensionEvent}），
 * 留一行日志，接缓存失效、接回补批次之前看得到事件确实发出来了。日志里只有标识和编码。
 */
public class DimensionEventLogger {

    private static final Logger LOG = LoggerFactory.getLogger(DimensionEventLogger.class);

    @EventListener
    public void on(DimensionEvent event) {
        LOG.info("统计维度与取值表的领域事件：{}", event);
    }
}
