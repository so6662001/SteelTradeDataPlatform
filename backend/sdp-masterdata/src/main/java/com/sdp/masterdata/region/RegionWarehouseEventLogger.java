package com.sdp.masterdata.region;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;

/**
 * 把地区与标准仓库的领域事件写进日志。现在没有别的地方要用这些事件（见 {@link RegionWarehouseEvent}），
 * 留一行日志，接通知、接缓存失效之前看得到事件确实发出来了。日志里只有标识和代码，没有名称和地址。
 */
public class RegionWarehouseEventLogger {

    private static final Logger LOG = LoggerFactory.getLogger(RegionWarehouseEventLogger.class);

    @EventListener
    public void on(RegionWarehouseEvent event) {
        LOG.info("地区与标准仓库的领域事件：{}", event);
    }
}
