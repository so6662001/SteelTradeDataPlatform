package com.sdp.masterdata.category;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;

/**
 * 把品类树的领域事件写进日志。现在没有别的地方听这些事件（见 {@link CategoryEvent}），
 * 留一行日志，接通知、接缓存失效之前看得到事件确实发出来了。日志里只有标识和编码。
 */
public class CategoryEventLogger {

    private static final Logger LOG = LoggerFactory.getLogger(CategoryEventLogger.class);

    @EventListener
    public void on(CategoryEvent event) {
        LOG.info("品类树的领域事件：{}", event);
    }
}
