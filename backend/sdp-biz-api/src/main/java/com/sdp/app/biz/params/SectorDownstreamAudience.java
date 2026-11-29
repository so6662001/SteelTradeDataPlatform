package com.sdp.app.biz.params;

import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorStatus;
import java.util.List;
import java.util.function.Consumer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 按板块状态列出全部下游企业：有下游身份、状态不是“已退出”的都算（入驻中、正常、已暂停、退出冷静期）。
 * 已退出的企业不在板块里了，不再通知。PRD 08 第 8.2 节只写“全部下游的企业管理员”，算到哪些状态是〔开发设计〕。
 */
@Component
public class SectorDownstreamAudience implements DownstreamAudience {

    private final ObjectProvider<EnterpriseQueries> enterprises;

    public SectorDownstreamAudience(ObjectProvider<EnterpriseQueries> enterprises) {
        this.enterprises = enterprises;
    }

    @Override
    public void forEachBatch(int batchSize, Consumer<List<Long>> consumer) {
        EnterpriseQueries queries = enterprises.getObject();
        int walk = Math.min(batchSize, EnterpriseQueries.MAX_WALK_BATCH);
        long before = Long.MAX_VALUE;
        while (true) {
            List<DownstreamStatus> page = queries.downstreamStatusesBefore(before, walk);
            List<Long> ids = page.stream().filter(status -> status.status() != SectorStatus.EXITED)
                    .map(DownstreamStatus::enterpriseId).toList();
            if (!ids.isEmpty()) {
                consumer.accept(ids);
            }
            if (page.size() < walk) {
                return;
            }
            before = page.get(page.size() - 1).enterpriseId();
        }
    }
}
