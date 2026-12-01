package com.sdp.masterdata.dict;

import com.sdp.masterdata.category.CategoryEvent;
import com.sdp.masterdata.dimension.DimensionEvent;
import com.sdp.masterdata.material.MaterialEvent;
import com.sdp.masterdata.mill.MillEvent;
import com.sdp.masterdata.region.RegionWarehouseEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;

/**
 * 主数据变更生效时让字典缓存失效。
 *
 * <p>主数据变更流程自己不发“字典版本变了”的事件，生效的时候发的是四个模块各自的领域事件（整张单的事务提交以后才发），
 * 行政区划同步发的是地区包的事件。这里都听，听到任何一个就让九种字典全部重新核对版本号：一次核对只是一次点查，
 * 比去算“这个事件涉及哪几种字典”省事，也不会漏。
 *
 * <p>这些事件是进程内的，只有变更生效的那个进程（业务后台）听得到，而且不保证送达。所以它只是让这个进程不用等
 * 信任期；别的实例、别的应用，以及事件丢了的时候，靠 {@link DictCache} 自己隔一个信任期核对一次版本号。
 */
public class DictCacheInvalidator {

    private static final Logger LOG = LoggerFactory.getLogger(DictCacheInvalidator.class);

    private final DictCache cache;

    public DictCacheInvalidator(DictCache cache) {
        this.cache = cache;
    }

    @EventListener
    public void on(CategoryEvent event) {
        invalidate(event);
    }

    @EventListener
    public void on(DimensionEvent event) {
        invalidate(event);
    }

    @EventListener
    public void on(MaterialEvent event) {
        invalidate(event);
    }

    @EventListener
    public void on(MillEvent event) {
        invalidate(event);
    }

    /** 标准仓库不在字典里，只听行政区划同步。 */
    @EventListener
    public void on(RegionWarehouseEvent.RegionSynced event) {
        invalidate(event);
    }

    private void invalidate(Object event) {
        LOG.debug("收到 {}，字典缓存重新核对版本号", event.getClass().getSimpleName());
        cache.invalidateAll();
    }
}
