package com.sdp.masterdata.material;

import com.sdp.masterdata.mill.MillEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;

/**
 * 把材质牌号、生产厂家与品牌的领域事件写进日志。现在没有别的地方听这些事件（见 {@link MaterialEvent}、{@link MillEvent}），
 * 留一行日志，接字典缓存失效之前看得到事件确实发出来了。日志里只有标识、编码和企业标识。
 */
public class MaterialEventLogger {

    private static final Logger LOG = LoggerFactory.getLogger(MaterialEventLogger.class);

    @EventListener
    public void on(MaterialEvent event) {
        LOG.info("材质牌号的领域事件：{}", event);
    }

    @EventListener
    public void on(MillEvent event) {
        LOG.info("生产厂家与品牌的领域事件：{}", event);
    }
}
