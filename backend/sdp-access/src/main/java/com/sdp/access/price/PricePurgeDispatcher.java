package com.sdp.access.price;

import com.sdp.access.AccessTime;
import com.sdp.access.price.persistence.biz.JdbcPricePurgeStore;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把登记好的清除请求交给数据处理服务。
 *
 * <p>请求先登记进表（和留痕在一个事务里），事务提交以后才发消息：消息发出去了而请求没有登记上的事不会有。
 * 发成功了把请求推到“已交出去”；没有出口或者发的时候出错，请求停在“已登记”，不报错给页面（请求已经收下），
 * 之后由 {@link #redispatch} 补发。消息可能发出去不止一次（发成功了但推状态之前进程没了），执行方按请求标识认重复。
 */
public class PricePurgeDispatcher {

    private static final Logger log = LoggerFactory.getLogger(PricePurgeDispatcher.class);

    private final JdbcPricePurgeStore requests;
    private final PricePurgePublisher publisher;
    private final Clock clock;

    public PricePurgeDispatcher(JdbcPricePurgeStore requests, PricePurgePublisher publisher, Clock clock) {
        this.requests = requests;
        this.publisher = publisher;
        this.clock = clock;
    }

    /**
     * 把一个已登记的请求交出去。
     *
     * @return 交出去了没有
     */
    public boolean dispatch(PricePurgeRequest request) {
        if (request.status() != PricePurgeRequest.Status.REQUESTED) {
            return false;
        }
        try {
            if (!publisher.publish(PricePurgeMessage.of(request))) {
                return false;
            }
        } catch (RuntimeException e) {
            log.error("清除已上传价格的请求没有交出去，留着等补发 requestId={}", request.requestId(), e);
            return false;
        }
        requests.markDispatched(request.requestId(), AccessTime.now(clock));
        return true;
    }

    /**
     * 补发停在“已登记”的请求，先提交的先发。
     *
     * @param limit 这一次最多发多少个
     * @return 这一次交出去多少个
     */
    public int redispatch(int limit) {
        List<PricePurgeRequest> waiting = requests.undispatched(limit);
        int sent = 0;
        for (PricePurgeRequest each : waiting) {
            if (!dispatch(each)) {
                // 一个发不出去，后面的多半也发不出去；同一家企业的还要保住先后
                break;
            }
            sent++;
        }
        return sent;
    }
}
